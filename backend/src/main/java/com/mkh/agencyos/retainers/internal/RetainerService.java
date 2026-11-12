package com.mkh.agencyos.retainers.internal;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.billing.BillingApi;
import com.mkh.agencyos.clients.ClientsApi;
import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.ids.Ids;
import com.mkh.agencyos.common.persistence.Db;
import com.mkh.agencyos.common.security.CurrentUser;
import com.mkh.agencyos.common.security.CurrentUsers;
import com.mkh.agencyos.common.time.BusinessClock;
import com.mkh.agencyos.documents.MoneyText;
import com.mkh.agencyos.notifications.EmailMessage;
import com.mkh.agencyos.notifications.EmailOutbox;
import com.mkh.agencyos.notifications.InAppNotifications;
import com.mkh.agencyos.retainers.RetainersApi;
import com.mkh.agencyos.settings.SettingsApi;
import com.mkh.agencyos.users.UserDirectory;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Monthly retainers (MP §6.H). Each billing date produces one draft invoice for the coming month,
 * created {@code retainerDraftLeadDays} before the date; the Founder reviews and issues it. The unique
 * (retainer, period_start) constraint makes generation idempotent. No draft is created for a period
 * starting after the renewal date (the retainer must be renewed first).
 */
@Service
@Transactional
public class RetainerService implements RetainersApi {

    record Retainer(UUID id, String code, UUID clientId, UUID serviceId, String title, String currency, BigDecimal monthlyAmount, BigDecimal taxRate,
                    int billingDay, LocalDate startDate, LocalDate nextBillingDate, LocalDate renewalDate, String status, int version) { }

    private final JdbcClient jdbc;
    private final SettingsApi settings;
    private final ClientsApi clients;
    private final BillingApi billing;
    private final AuditTrail audit;
    private final BusinessClock clock;
    private final EmailOutbox email;
    private final InAppNotifications inApp;
    private final UserDirectory users;

    RetainerService(JdbcClient jdbc, SettingsApi settings, ClientsApi clients, BillingApi billing, AuditTrail audit, BusinessClock clock,
                    EmailOutbox email, InAppNotifications inApp, UserDirectory users) {
        this.jdbc = jdbc; this.settings = settings; this.clients = clients; this.billing = billing; this.audit = audit; this.clock = clock;
        this.email = email; this.inApp = inApp; this.users = users;
    }

    @Override
    public UUID create(NewRetainer r) {
        clients.find(r.clientId()).orElseThrow(() -> ApiException.field("clientId", "Client not found."));
        if (r.monthlyAmount() == null || r.monthlyAmount().signum() <= 0) throw ApiException.field("monthlyAmount", "Enter a monthly amount above zero.");
        if (r.billingDay() < 1 || r.billingDay() > 28) throw ApiException.field("billingDay", "Billing day must be between 1 and 28.");
        LocalDate start = r.startDate() == null ? clock.today() : r.startDate();
        if (r.renewalDate() != null && r.renewalDate().isBefore(start)) throw ApiException.field("renewalDate", "The renewal date is before the start date.");
        BigDecimal tax = billing.resolveTaxRate(r.serviceId(), r.taxRate());
        UUID id = Ids.newId();
        String code = settings.nextNumber("RETAINER");
        jdbc.sql("""
                INSERT INTO retainer (id, retainer_code, client_id, service_id, package_id, source_quotation_id, source_quotation_item_id, title, currency,
                  monthly_amount, tax_rate, billing_day, start_date, next_billing_date, renewal_date, created_by)
                VALUES (:id, :code, :c, :s, :p, :q, :qi, :title, :cur, :amt, :tax, :day, :start, :next, :renew, :by)""")
                .param("id", id).param("code", code).param("c", r.clientId()).param("s", r.serviceId()).param("p", r.packageId())
                .param("q", r.sourceQuotationId()).param("qi", r.sourceQuotationItemId()).param("title", r.title().trim()).param("cur", r.currency())
                .param("amt", r.monthlyAmount()).param("tax", tax).param("day", r.billingDay()).param("start", start)
                .param("next", firstBillingDate(start, r.billingDay())).param("renew", r.renewalDate())
                .param("by", CurrentUsers.optional().map(CurrentUser::id).orElse(null)).update();
        audit.record("RETAINER_CREATED", "retainer", id, null, Map.of("code", code, "monthlyAmount", r.monthlyAmount().toPlainString(), "currency", r.currency()));
        audit.activity("client", r.clientId(), "RETAINER_CREATED", Map.of("retainerId", id.toString(), "title", r.title()));
        return id;
    }

    /** First billing date on or after the start date (MP §6.H "billing date"). */
    static LocalDate firstBillingDate(LocalDate start, int billingDay) {
        LocalDate candidate = start.withDayOfMonth(billingDay);
        return candidate.isBefore(start) ? candidate.plusMonths(1) : candidate;
    }

    /** Changes apply to drafts generated from now on; existing invoices never change (C-06 spirit). */
    void update(UUID id, int version, String title, BigDecimal monthlyAmount, BigDecimal taxRate, int billingDay, LocalDate renewalDate) {
        Retainer r = lock(id);
        if (r.status().equals("CANCELLED") || r.status().equals("ENDED")) throw ApiException.invalid("RETAINER_CLOSED", "Closed retainers cannot be edited.");
        if (monthlyAmount == null || monthlyAmount.signum() <= 0) throw ApiException.field("monthlyAmount", "Enter a monthly amount above zero.");
        if (billingDay < 1 || billingDay > 28) throw ApiException.field("billingDay", "Billing day must be between 1 and 28.");
        if (renewalDate != null && renewalDate.isBefore(r.startDate())) throw ApiException.field("renewalDate", "The renewal date is before the start date.");
        LocalDate next = r.nextBillingDate();
        if (billingDay != r.billingDay() && next != null) {
            // restart after the last drafted period so periods never overlap
            LocalDate lastEnd = jdbc.sql("SELECT max(period_end) FROM invoice WHERE retainer_id = :id AND status <> 'CANCELLED'").param("id", id)
                    .query(LocalDate.class).list().stream().filter(java.util.Objects::nonNull).findFirst().orElse(null);
            LocalDate from = lastEnd == null ? r.startDate() : lastEnd.plusDays(1);
            if (from.isBefore(clock.today())) from = clock.today();
            next = firstBillingDate(from, billingDay);
        }
        Db.requireUpdated(jdbc.sql("""
                UPDATE retainer SET title = :t, monthly_amount = :a, tax_rate = :tax, billing_day = :d, next_billing_date = :next, renewal_date = :rn,
                  version = version + 1 WHERE id = :id AND version = :v""")
                .param("t", title.trim()).param("a", monthlyAmount).param("tax", taxRate == null ? r.taxRate() : taxRate).param("d", billingDay)
                .param("next", next).param("rn", renewalDate).param("id", id).param("v", version).update());
        audit.record("RETAINER_UPDATED", "retainer", id, Map.of("monthlyAmount", r.monthlyAmount().toPlainString(), "billingDay", r.billingDay()),
                Map.of("monthlyAmount", monthlyAmount.toPlainString(), "billingDay", billingDay));
    }

    void pause(UUID id) {
        Retainer r = lock(id);
        if (!r.status().equals("ACTIVE")) throw ApiException.invalid("NOT_ACTIVE", "Only active retainers can be paused.");
        jdbc.sql("UPDATE retainer SET status = 'PAUSED', paused_at = now(), version = version + 1 WHERE id = :id").param("id", id).update();
        audit.record("RETAINER_PAUSED", "retainer", id);
    }

    /** Resuming skips billing dates that passed while paused; billing restarts at the next date from today. */
    void resume(UUID id) {
        Retainer r = lock(id);
        if (!r.status().equals("PAUSED")) throw ApiException.invalid("NOT_PAUSED", "Only paused retainers can be resumed.");
        LocalDate next = r.nextBillingDate() != null && !r.nextBillingDate().isBefore(clock.today()) ? r.nextBillingDate() : firstBillingDate(clock.today(), r.billingDay());
        jdbc.sql("UPDATE retainer SET status = 'ACTIVE', paused_at = NULL, next_billing_date = :n, version = version + 1 WHERE id = :id")
                .param("n", next).param("id", id).update();
        audit.record("RETAINER_RESUMED", "retainer", id, null, Map.of("nextBillingDate", next.toString()));
    }

    void cancel(UUID id, String reason) {
        if (reason == null || reason.isBlank()) throw ApiException.field("reason", "Give a reason for cancelling.");
        Retainer r = lock(id);
        if (r.status().equals("CANCELLED") || r.status().equals("ENDED")) throw ApiException.invalid("RETAINER_CLOSED", "This retainer is already closed.");
        jdbc.sql("UPDATE retainer SET status = 'CANCELLED', cancelled_at = now(), cancel_reason = :r, next_billing_date = NULL, version = version + 1 WHERE id = :id")
                .param("r", reason.trim()).param("id", id).update();
        audit.record("RETAINER_CANCELLED", "retainer", id, Map.of("status", r.status()), Map.of("reason", reason));
    }

    /** Extends the term: the new renewal date must be later than the current one. */
    void renew(UUID id, LocalDate newRenewalDate) {
        Retainer r = lock(id);
        if (!r.status().equals("ACTIVE") && !r.status().equals("PAUSED")) throw ApiException.invalid("RETAINER_CLOSED", "Only open retainers can be renewed.");
        if (newRenewalDate == null || (r.renewalDate() != null && !newRenewalDate.isAfter(r.renewalDate())) || newRenewalDate.isBefore(clock.today()))
            throw ApiException.field("renewalDate", "Choose a renewal date later than the current one and not in the past.");
        jdbc.sql("UPDATE retainer SET renewal_date = :d, version = version + 1 WHERE id = :id").param("d", newRenewalDate).param("id", id).update();
        audit.record("RETAINER_RENEWED", "retainer", id, r.renewalDate() == null ? null : Map.of("renewalDate", r.renewalDate().toString()),
                Map.of("renewalDate", newRenewalDate.toString()));
    }

    /** Creates the draft for the next billing date of one retainer if it is within the lead window. Returns the invoice id or null. */
    UUID generateDraftIfDue(UUID id) {
        Retainer r = lock(id);
        if (!r.status().equals("ACTIVE") || r.nextBillingDate() == null) return null;
        int lead = settings.company().retainerDraftLeadDays();
        if (r.nextBillingDate().minusDays(lead).isAfter(clock.today())) return null;
        LocalDate periodStart = r.nextBillingDate();
        if (r.renewalDate() != null && periodStart.isAfter(r.renewalDate())) return null;
        LocalDate periodEnd = periodStart.plusMonths(1).minusDays(1);
        if (r.renewalDate() != null && periodEnd.isAfter(r.renewalDate())) periodEnd = r.renewalDate();
        boolean exists = jdbc.sql("SELECT EXISTS (SELECT 1 FROM invoice WHERE retainer_id = :id AND period_start = :ps)")
                .param("id", id).param("ps", periodStart).query(Boolean.class).single();
        UUID invoiceId = null;
        if (!exists) {
            String desc = r.title() + " — " + MoneyText.date(periodStart) + " to " + MoneyText.date(periodEnd);
            invoiceId = billing.createDraft(new BillingApi.NewInvoice(r.clientId(), "RETAINER", null, r.id(), periodStart, periodEnd, null, r.currency(),
                    null, null, List.of(new BillingApi.NewLine(r.serviceId(), desc, BigDecimal.ONE, r.monthlyAmount(), BigDecimal.ZERO, r.taxRate(), null)),
                    null));
        }
        jdbc.sql("UPDATE retainer SET next_billing_date = :n WHERE id = :id").param("n", periodStart.plusMonths(1)).param("id", id).update();
        if (r.renewalDate() != null && periodStart.plusMonths(1).isAfter(r.renewalDate())) {
            // last period inside the term was drafted; the retainer stays ACTIVE until renewed or the renewal date passes
            audit.activity("retainer", id, "LAST_PERIOD_DRAFTED", Map.of("renewalDate", r.renewalDate().toString()));
        }
        return invoiceId;
    }

    /** Retainers with a billing date inside the draft lead window (the job processes each in its own transaction). */
    @Transactional(readOnly = true)
    List<UUID> dueRetainerIds() {
        return jdbc.sql("SELECT id FROM retainer WHERE status = 'ACTIVE' AND next_billing_date IS NOT NULL AND next_billing_date - :lead <= :today")
                .param("lead", settings.company().retainerDraftLeadDays()).param("today", clock.today()).query(UUID.class).list();
    }

    /** One summary email and notification to the Founder after a job run that created drafts. */
    void announceDrafts(int count) {
        if (count <= 0) return;
        users.founder().ifPresent(f -> {
            email.enqueue(new EmailMessage("retainer-drafts", f.email(), Map.of("name", f.fullName(), "count", count, "link", "/billing/invoices?status=DRAFT&type=RETAINER"),
                    "retainer-drafts:" + clock.today(), false, null, null));
            inApp.notify(f.id(), "RETAINER_DRAFTS", count + " retainer invoice draft(s) ready", "Review and issue them.",
                    "/billing/invoices?status=DRAFT&type=RETAINER", null, null);
        });
    }

    /** Daily: retainers whose renewal date is 14 days away (or 3 days away) remind the Founder; past renewal dates end the retainer. */
    int renewalReminders() {
        LocalDate today = clock.today();
        int sent = 0;
        record Due(UUID id, String title, UUID clientId, LocalDate renewalDate) { }
        List<Due> due = jdbc.sql("SELECT id, title, client_id, renewal_date FROM retainer WHERE status IN ('ACTIVE','PAUSED') AND renewal_date IN (:d14, :d3)")
                .param("d14", today.plusDays(14)).param("d3", today.plusDays(3))
                .query((rs, n) -> new Due(Db.uuid(rs, "id"), rs.getString("title"), Db.uuid(rs, "client_id"), Db.date(rs, "renewal_date"))).list();
        var founder = users.founder();
        for (Due d : due) {
            if (founder.isEmpty()) break;
            var f = founder.get();
            String clientName = clients.find(d.clientId()).map(ClientsApi.ClientRef::name).orElse("");
            email.enqueue(new EmailMessage("retainer-renewal", f.email(), Map.of("name", f.fullName(), "title", d.title(), "clientName", clientName,
                    "renewalDate", MoneyText.date(d.renewalDate()), "link", "/billing/retainers/" + d.id()),
                    "retainer-renewal:" + d.id() + ":" + d.renewalDate() + ":" + today, false, "retainer", d.id()));
            inApp.notify(f.id(), "RETAINER_RENEWAL", "Retainer renews " + MoneyText.date(d.renewalDate()), d.title() + " — " + clientName,
                    "/billing/retainers/" + d.id(), "retainer", d.id());
            sent++;
        }
        List<UUID> ended = jdbc.sql("""
                UPDATE retainer SET status = 'ENDED', next_billing_date = NULL, version = version + 1
                WHERE status IN ('ACTIVE','PAUSED') AND renewal_date < :today RETURNING id""").param("today", today).query(UUID.class).list();
        ended.forEach(id -> audit.record("RETAINER_ENDED", "retainer", id, null, Map.of("reason", "Renewal date passed without renewal")));
        return sent;
    }

    Retainer find(UUID id) {
        return jdbc.sql("SELECT * FROM retainer WHERE id = :id").param("id", id).query(RetainerService::map).optional().orElseThrow(() -> ApiException.notFound("Retainer"));
    }

    private Retainer lock(UUID id) {
        return jdbc.sql("SELECT * FROM retainer WHERE id = :id FOR UPDATE").param("id", id).query(RetainerService::map).optional()
                .orElseThrow(() -> ApiException.notFound("Retainer"));
    }

    static Retainer map(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Retainer(Db.uuid(rs, "id"), rs.getString("retainer_code"), Db.uuid(rs, "client_id"), Db.uuid(rs, "service_id"), rs.getString("title"),
                rs.getString("currency"), rs.getBigDecimal("monthly_amount"), rs.getBigDecimal("tax_rate"), rs.getInt("billing_day"), Db.date(rs, "start_date"),
                Db.date(rs, "next_billing_date"), Db.date(rs, "renewal_date"), rs.getString("status"), rs.getInt("version"));
    }
}
