package com.mkh.agencyos.quotations.internal;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.billing.BillingApi;
import com.mkh.agencyos.billing.domain.DocumentCalculator;
import com.mkh.agencyos.billing.domain.DocumentDiscount;
import com.mkh.agencyos.billing.domain.DocumentLine;
import com.mkh.agencyos.billing.domain.DocumentTotals;
import com.mkh.agencyos.clients.ClientsApi;
import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.ids.Ids;
import com.mkh.agencyos.common.money.CurrencyCode;
import com.mkh.agencyos.common.money.Money;
import com.mkh.agencyos.common.persistence.Db;
import com.mkh.agencyos.common.security.CurrentUser;
import com.mkh.agencyos.common.security.CurrentUsers;
import com.mkh.agencyos.common.time.BusinessClock;
import com.mkh.agencyos.documents.DocumentKind;
import com.mkh.agencyos.documents.DocumentRenderer;
import com.mkh.agencyos.documents.InvoiceSheet;
import com.mkh.agencyos.documents.MoneyText;
import com.mkh.agencyos.files.FileCategory;
import com.mkh.agencyos.files.FileStore;
import com.mkh.agencyos.leads.LeadsApi;
import com.mkh.agencyos.notifications.EmailMessage;
import com.mkh.agencyos.notifications.EmailOutbox;
import com.mkh.agencyos.projects.ProjectsApi;
import com.mkh.agencyos.retainers.RetainersApi;
import com.mkh.agencyos.settings.SettingsApi;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Quotations (C-05) with one-time and monthly lines. The document discount applies to one-time lines
 * only; monthly lines carry their own line discounts (autonomous default D-Q1, docs/00 §5). Accepting
 * converts in one transaction (docs/01 §6.3): client, one draft invoice for one-time lines, one retainer
 * per monthly line, optional project. Lines are copied once and linked back (P-22).
 */
@Service
@Transactional
class QuotationService {

    record Header(UUID id, String number, UUID leadId, UUID clientId, String title, String currency, LocalDate issueDate, LocalDate validUntil,
                  String status, String discountType, BigDecimal discountValue, BigDecimal subtotalOneTime, BigDecimal subtotalMonthly,
                  BigDecimal discountTotal, BigDecimal taxOneTime, BigDecimal taxMonthly, BigDecimal totalOneTime, BigDecimal totalMonthly,
                  String notes, String terms, UUID pdfFileId, int version) { }

    record Item(UUID id, int lineNo, UUID serviceId, UUID packageId, String description, String billingType, BigDecimal quantity, BigDecimal unitPrice,
                BigDecimal discountAmount, BigDecimal taxRate, BigDecimal lineSubtotal, BigDecimal lineTax, BigDecimal lineTotal, LocalDate retainerStartDate) { }

    record NewItem(UUID serviceId, UUID packageId, String description, String billingType, BigDecimal quantity, BigDecimal unitPrice,
                   BigDecimal discountAmount, BigDecimal taxRate, LocalDate retainerStartDate) { }

    record Draft(UUID leadId, UUID clientId, String title, String currency, String discountType, BigDecimal discountValue, LocalDate validUntil,
                 List<NewItem> items, String notes, String terms) { }

    record Conversion(UUID clientId, UUID invoiceId, List<UUID> retainerIds, UUID projectId) { }

    private final JdbcClient jdbc;
    private final SettingsApi settings;
    private final ClientsApi clients;
    private final LeadsApi leads;
    private final BillingApi billing;
    private final RetainersApi retainers;
    private final ProjectsApi projects;
    private final DocumentRenderer renderer;
    private final FileStore files;
    private final EmailOutbox email;
    private final AuditTrail audit;
    private final BusinessClock clock;

    QuotationService(JdbcClient jdbc, SettingsApi settings, ClientsApi clients, LeadsApi leads, BillingApi billing, RetainersApi retainers,
                     ProjectsApi projects, DocumentRenderer renderer, FileStore files, EmailOutbox email, AuditTrail audit, BusinessClock clock) {
        this.jdbc = jdbc; this.settings = settings; this.clients = clients; this.leads = leads; this.billing = billing; this.retainers = retainers;
        this.projects = projects; this.renderer = renderer; this.files = files; this.email = email; this.audit = audit; this.clock = clock;
    }

    // ---- drafts ----------------------------------------------------------------------------------

    UUID create(Draft d) {
        validateParty(d.leadId(), d.clientId());
        UUID id = Ids.newId();
        jdbc.sql("""
                INSERT INTO quotation (id, lead_id, client_id, title, currency, discount_type, discount_value, valid_until, notes, terms, created_by)
                VALUES (:id, :lead, :client, :title, :cur, :dt, :dv, :vu, :notes, :terms, :by)""")
                .param("id", id).param("lead", d.leadId()).param("client", d.clientId()).param("title", d.title().trim()).param("cur", d.currency())
                .param("dt", d.discountType()).param("dv", d.discountValue()).param("vu", d.validUntil()).param("notes", d.notes()).param("terms", d.terms())
                .param("by", CurrentUsers.require().id()).update();
        replaceItems(id, d);
        audit.record("QUOTATION_CREATED", "quotation", id);
        return id;
    }

    void update(UUID id, int version, Draft d) {
        Header h = lock(id);
        if (!h.status().equals("DRAFT")) throw ApiException.invalid("QUOTATION_SENT", "Sent quotations cannot be edited. Duplicate it to make a revision.");
        validateParty(d.leadId(), d.clientId());
        Db.requireUpdated(jdbc.sql("""
                UPDATE quotation SET lead_id = :lead, client_id = :client, title = :title, currency = :cur, discount_type = :dt, discount_value = :dv,
                  valid_until = :vu, notes = :notes, terms = :terms, version = version + 1 WHERE id = :id AND version = :v""")
                .param("lead", d.leadId()).param("client", d.clientId()).param("title", d.title().trim()).param("cur", d.currency())
                .param("dt", d.discountType()).param("dv", d.discountValue()).param("vu", d.validUntil()).param("notes", d.notes()).param("terms", d.terms())
                .param("id", id).param("v", version).update());
        replaceItems(id, d);
    }

    void deleteDraft(UUID id) {
        Header h = lock(id);
        if (!h.status().equals("DRAFT")) throw ApiException.invalid("QUOTATION_SENT", "Only drafts can be deleted. Cancel a sent quotation instead.");
        jdbc.sql("DELETE FROM quotation WHERE id = :id").param("id", id).update();
        audit.record("QUOTATION_DELETED", "quotation", id);
    }

    /** New draft with the same party and lines (revisions after a client asks for changes). */
    UUID duplicate(UUID id) {
        Header h = header(id);
        List<NewItem> items = items(id).stream().map(i -> new NewItem(i.serviceId(), i.packageId(), i.description(), i.billingType(), i.quantity(),
                i.unitPrice(), i.discountAmount(), i.taxRate(), i.retainerStartDate())).toList();
        UUID copy = create(new Draft(h.leadId(), h.clientId(), h.title(), h.currency(), h.discountType(), h.discountValue(), null, items, h.notes(), h.terms()));
        audit.activity("quotation", copy, "DUPLICATED_FROM", Map.of("quotationId", id.toString(), "number", h.number() == null ? "" : h.number()));
        return copy;
    }

    private void validateParty(UUID leadId, UUID clientId) {
        if (leadId == null && clientId == null) throw ApiException.field("clientId", "Choose a client or a lead.");
        if (clientId != null) clients.find(clientId).orElseThrow(() -> ApiException.field("clientId", "Client not found."));
        if (leadId != null) {
            var lead = leads.find(leadId).orElseThrow(() -> ApiException.field("leadId", "Lead not found."));
            if (lead.status().equals("LOST")) throw ApiException.field("leadId", "This lead is marked lost. Reopen it first.");
        }
    }

    private void replaceItems(UUID id, Draft d) {
        if (d.items() == null || d.items().isEmpty()) throw ApiException.field("items", "Add at least one line.");
        CurrencyCode cur = CurrencyCode.valueOf(d.currency());
        List<Integer> oneTimeIdx = new ArrayList<>(), monthlyIdx = new ArrayList<>();
        List<DocumentLine> oneTime = new ArrayList<>(), monthly = new ArrayList<>();
        List<BigDecimal> rates = new ArrayList<>();
        for (int i = 0; i < d.items().size(); i++) {
            NewItem it = d.items().get(i);
            BigDecimal rate = billing.resolveTaxRate(it.serviceId(), it.taxRate());
            rates.add(rate);
            DocumentLine line;
            try {
                line = new DocumentLine(it.quantity(), it.unitPrice(), it.discountAmount() == null ? BigDecimal.ZERO : it.discountAmount(), rate);
            } catch (IllegalArgumentException e) {
                throw ApiException.field("items[" + i + "]", e.getMessage());
            }
            if ("MONTHLY".equals(it.billingType())) { monthly.add(line); monthlyIdx.add(i); } else { oneTime.add(line); oneTimeIdx.add(i); }
        }
        DocumentTotals ot, mt;
        try {
            DocumentDiscount discount = d.discountType() == null || d.discountValue() == null || d.discountValue().signum() == 0
                    ? DocumentDiscount.NONE : new DocumentDiscount(DocumentDiscount.Type.valueOf(d.discountType()), d.discountValue());
            if (oneTime.isEmpty() && discount != DocumentDiscount.NONE) throw new IllegalArgumentException("The quotation discount applies to one-time lines; this quotation has none.");
            ot = oneTime.isEmpty() ? null : DocumentCalculator.calculate(cur, oneTime, discount);
            mt = monthly.isEmpty() ? null : DocumentCalculator.calculate(cur, monthly, DocumentDiscount.NONE);
        } catch (IllegalArgumentException e) {
            throw ApiException.field("discountValue", e.getMessage());
        }
        Map<Integer, DocumentTotals.LineAmounts> amounts = new LinkedHashMap<>();
        for (int k = 0; k < oneTimeIdx.size(); k++) amounts.put(oneTimeIdx.get(k), ot.lines().get(k));
        for (int k = 0; k < monthlyIdx.size(); k++) amounts.put(monthlyIdx.get(k), mt.lines().get(k));
        jdbc.sql("DELETE FROM quotation_item WHERE quotation_id = :id").param("id", id).update();
        for (int i = 0; i < d.items().size(); i++) {
            NewItem it = d.items().get(i);
            var a = amounts.get(i);
            jdbc.sql("""
                    INSERT INTO quotation_item (id, quotation_id, line_no, service_id, package_id, description, billing_type, quantity, unit_price,
                      discount_amount, tax_rate, line_subtotal, line_tax, line_total, retainer_start_date)
                    VALUES (:id, :q, :no, :s, :p, :desc, :bt, :qty, :price, :disc, :rate, :sub, :tax, :total, :rs)""")
                    .param("id", Ids.newId()).param("q", id).param("no", i + 1).param("s", it.serviceId()).param("p", it.packageId())
                    .param("desc", it.description().trim()).param("bt", "MONTHLY".equals(it.billingType()) ? "MONTHLY" : "ONE_TIME")
                    .param("qty", it.quantity()).param("price", it.unitPrice()).param("disc", lineDiscount(it.discountAmount())).param("rate", rates.get(i))
                    .param("sub", a.lineSubtotal().amount()).param("tax", a.lineTax().amount()).param("total", a.lineTotal().amount())
                    .param("rs", "MONTHLY".equals(it.billingType()) ? it.retainerStartDate() : null).update();
        }
        Money zero = Money.zero(cur);
        jdbc.sql("""
                UPDATE quotation SET subtotal_one_time = :s1, subtotal_monthly = :s2, discount_total = :d, tax_total_one_time = :t1, tax_total_monthly = :t2,
                  total_one_time = :g1, total_monthly = :g2 WHERE id = :id""")
                .param("s1", (ot == null ? zero : ot.subtotal()).amount()).param("s2", (mt == null ? zero : mt.subtotal()).amount())
                .param("d", (ot == null ? zero : ot.discountTotal()).amount())
                .param("t1", (ot == null ? zero : ot.taxTotal()).amount()).param("t2", (mt == null ? zero : mt.taxTotal()).amount())
                .param("g1", (ot == null ? zero : ot.total()).amount()).param("g2", (mt == null ? zero : mt.total()).amount()).param("id", id).update();
    }

    /** Sets (or clears) the number a DRAFT will be sent under; the stored value is what the UI, PDF and file name show. */
    void setDraftNumber(UUID id, String raw) {
        Header h = lock(id);
        if (!h.status().equals("DRAFT")) throw ApiException.invalid("ALREADY_SENT", "The number of a sent quotation cannot be changed.");
        String number = raw == null || raw.isBlank() ? null : raw.trim();
        if (number != null && !com.mkh.agencyos.settings.SettingsApi.DOCUMENT_NUMBER.matcher(number).matches()) {
            throw ApiException.field("number", "Use 1-20 letters, digits, - / _ or . (for example 276 or Q-276).");
        }
        if (number != null && numberTaken(number, id)) throw ApiException.field("number", "Quotation number " + number + " is already used.");
        jdbc.sql("UPDATE quotation SET number = :n WHERE id = :id").param("n", number).param("id", id).update();
    }

    private boolean numberTaken(String number, UUID except) {
        return jdbc.sql("SELECT count(*) FROM quotation WHERE lower(number) = lower(:n) AND id <> :id").param("n", number).param("id", except)
                .query(Long.class).single() > 0;
    }

    private String nextFreeNumber(UUID id) {
        for (int i = 0; i < 10_000; i++) {
            String n = settings.nextNumber("QUOTATION");
            if (!numberTaken(n, id)) return n;
        }
        throw new IllegalStateException("No free quotation number found");
    }

    // ---- send / decide ---------------------------------------------------------------------------

    void send(UUID id, int version, boolean sendEmail) {
        Header h = lock(id);
        if (h.version() != version) throw ApiException.conflict("STALE_VERSION", "Someone else changed this quotation. Reload it and try again.");
        if (!h.status().equals("DRAFT")) throw ApiException.invalid("ALREADY_SENT", "This quotation was already sent.");
        if (h.totalOneTime().signum() == 0 && h.totalMonthly().signum() == 0) throw ApiException.invalid("ZERO_TOTAL", "A quotation must have an amount above zero.");
        Recipient r = recipient(h);
        if (sendEmail && (r.email() == null || r.email().isBlank()))
            throw ApiException.invalid("NO_RECIPIENT_EMAIL", "The client or lead has no email address. Send without email and share the PDF yourself.");
        LocalDate issue = clock.today();
        LocalDate valid = h.validUntil() != null && !h.validUntil().isBefore(issue) ? h.validUntil() : issue.plusDays(settings.company().quotationValidityDays());
        String number = h.number() != null ? h.number() : nextFreeNumber(id);
        if (h.number() != null) settings.reserveNumber("QUOTATION", number);
        jdbc.sql("UPDATE quotation SET number = :n, issue_date = :i, valid_until = :v, status = 'SENT', sent_at = now(), version = version + 1 WHERE id = :id")
                .param("n", number).param("i", issue).param("v", valid).param("id", id).update();
        byte[] pdf = renderer.invoice(sheet(id));
        var stored = files.storeGenerated("Quotation-" + number + ".pdf", "application/pdf", pdf, FileCategory.GENERATED_PDF, "quotation", id);
        jdbc.sql("UPDATE quotation SET pdf_file_id = :f WHERE id = :id").param("f", stored.id()).param("id", id).update();
        if (h.leadId() != null) leads.proposalSent(h.leadId());
        audit.record("QUOTATION_SENT", "quotation", id, null, Map.of("number", number));
        if (sendEmail) {
            email.enqueue(new EmailMessage("quotation-sent", r.email(), Map.of("clientName", r.name(), "number", number, "validUntil", MoneyText.date(valid)),
                    "quotation-sent:" + id, false, "quotation", id).withAttachment(stored.id()));
        }
    }

    void reject(UUID id, String reason) {
        Header h = lock(id);
        if (!h.status().equals("SENT") && !h.status().equals("EXPIRED")) throw ApiException.invalid("NOT_SENT", "Only sent quotations can be marked rejected.");
        jdbc.sql("UPDATE quotation SET status = 'REJECTED', rejected_at = now(), rejection_reason = :r, version = version + 1 WHERE id = :id")
                .param("r", reason == null || reason.isBlank() ? null : reason.trim()).param("id", id).update();
        audit.record("QUOTATION_REJECTED", "quotation", id, null, reason == null ? null : Map.of("reason", reason));
    }

    void cancel(UUID id) {
        Header h = lock(id);
        if (!h.status().equals("SENT") && !h.status().equals("EXPIRED")) throw ApiException.invalid("CANNOT_CANCEL", "Only sent or expired quotations can be cancelled. Delete drafts instead.");
        jdbc.sql("UPDATE quotation SET status = 'CANCELLED', version = version + 1 WHERE id = :id").param("id", id).update();
        audit.record("QUOTATION_CANCELLED", "quotation", id);
    }

    /**
     * Accept and convert (QUOTATION_CONVERT). Expired quotations can still be accepted when the client
     * confirms late; the Founder decides. Repeating is impossible: status check under row lock plus the
     * unique source_quotation_item_id on retainers.
     */
    Conversion acceptAndConvert(UUID id, boolean createProject, UUID projectManagerId, LocalDate projectStart) {
        Header h = lock(id);
        if (!h.status().equals("SENT") && !h.status().equals("EXPIRED")) throw ApiException.invalid("CANNOT_CONVERT", "Only sent quotations can be accepted.");
        UUID clientId = h.clientId();
        if (h.leadId() != null) {
            UUID fromLead = leads.convertAndWin(h.leadId(), h.currency());
            if (clientId == null) clientId = fromLead;
        }
        List<Item> items = items(id);
        UUID invoiceId = null;
        List<Item> oneTime = items.stream().filter(i -> i.billingType().equals("ONE_TIME")).toList();
        if (!oneTime.isEmpty()) {
            // lines carry their already-calculated per-line discount; the document discount is copied as-is so totals match exactly
            invoiceId = billing.createDraft(new BillingApi.NewInvoice(clientId, "ONE_TIME", id, null, null, null, null, h.currency(), h.discountType(),
                    h.discountValue(), oneTime.stream().map(i -> new BillingApi.NewLine(i.serviceId(), i.description(), i.quantity(), i.unitPrice(),
                    i.discountAmount(), i.taxRate(), i.id())).toList(), null));
        }
        List<UUID> retainerIds = new ArrayList<>();
        LocalDate today = clock.today();
        for (Item m : items.stream().filter(i -> i.billingType().equals("MONTHLY")).toList()) {
            LocalDate start = m.retainerStartDate() != null ? m.retainerStartDate() : today;
            BigDecimal monthlyNet = m.lineSubtotal();   // quantity × price − line discount, before tax (tax is applied on each retainer invoice)
            int billingDay = Math.min(start.getDayOfMonth(), 28);
            retainerIds.add(retainers.create(new RetainersApi.NewRetainer(clientId, m.serviceId(), m.packageId(), id, m.id(), m.description(), h.currency(),
                    monthlyNet, m.taxRate(), billingDay, start, null)));
        }
        UUID projectId = null;
        if (createProject) {
            UUID serviceId = items.stream().map(Item::serviceId).filter(java.util.Objects::nonNull).findFirst().orElse(null);
            projectId = projects.create(new ProjectsApi.NewProject(clientId, serviceId, h.title(), null, projectManagerId,
                    projectStart == null ? today : projectStart, null, h.totalOneTime().signum() > 0 ? h.totalOneTime() : null, h.currency(), id));
        }
        jdbc.sql("""
                UPDATE quotation SET status = 'CONVERTED', client_id = :c, accepted_at = now(), converted_at = now(), converted_by = :by, version = version + 1
                WHERE id = :id""").param("c", clientId).param("by", CurrentUsers.require().id()).param("id", id).update();
        audit.record("QUOTATION_CONVERTED", "quotation", id, null, Map.of("clientId", clientId.toString(), "invoiceId", String.valueOf(invoiceId),
                "retainers", retainerIds.size(), "projectId", String.valueOf(projectId)));
        audit.activity("client", clientId, "QUOTATION_ACCEPTED", Map.of("quotationId", id.toString(), "number", h.number()));
        return new Conversion(clientId, invoiceId, retainerIds, projectId);
    }

    /** Daily: SENT quotations past their validity become EXPIRED. */
    int expire() {
        return jdbc.sql("UPDATE quotation SET status = 'EXPIRED', version = version + 1 WHERE status = 'SENT' AND valid_until < :today")
                .param("today", clock.today()).update();
    }

    // ---- documents -------------------------------------------------------------------------------

    record Recipient(String line1, String line2, String name, String email) { }

    Recipient recipient(Header h) {
        if (h.clientId() != null) {
            var c = clients.find(h.clientId()).orElseThrow();
            return new Recipient(c.documentLine1(), c.documentLine2(), c.name(), c.email());
        }
        var l = leads.find(h.leadId()).orElseThrow();
        boolean company = l.company() != null && !l.company().isBlank();
        return new Recipient(company ? l.company() : l.name(), company ? l.name() : null, l.name(), l.email());
    }

    InvoiceSheet sheet(UUID id) {
        Header h = header(id);
        CurrencyCode cur = CurrencyCode.valueOf(h.currency());
        List<String> lines = items(id).stream().map(i -> (i.quantity().compareTo(BigDecimal.ONE) == 0 ? "" : i.quantity().stripTrailingZeros().toPlainString() + " × ")
                + i.description() + (i.billingType().equals("MONTHLY") ? " (monthly)" : "")).toList();
        List<InvoiceSheet.TotalBox> boxes = new ArrayList<>();
        BigDecimal tax = h.taxOneTime().add(h.taxMonthly());
        if (h.discountTotal().signum() > 0) boxes.add(new InvoiceSheet.TotalBox("Discount", MoneyText.format(Money.of(h.discountTotal(), cur))));
        if (tax.signum() > 0) boxes.add(new InvoiceSheet.TotalBox("Tax", MoneyText.format(Money.of(tax, cur))));
        if (h.totalOneTime().signum() > 0) boxes.add(new InvoiceSheet.TotalBox("TOTAL", MoneyText.format(Money.of(h.totalOneTime(), cur))));
        if (h.totalMonthly().signum() > 0) boxes.add(new InvoiceSheet.TotalBox("MONTHLY", MoneyText.format(Money.of(h.totalMonthly(), cur))));
        while (boxes.size() > 4) boxes.removeFirst();
        Recipient r = recipient(h);
        LocalDate issue = h.issueDate() == null ? clock.today() : h.issueDate();
        LocalDate valid = h.validUntil() == null ? issue.plusDays(settings.company().quotationValidityDays()) : h.validUntil();
        return new InvoiceSheet(DocumentKind.QUOTATION, h.number() == null ? "DRAFT" : h.number(), issue, valid, r.line1(), r.line2(), lines, boxes,
                issue.getYear());
    }

    // ---- reads -----------------------------------------------------------------------------------

    Header header(UUID id) {
        return jdbc.sql("SELECT * FROM quotation WHERE id = :id").param("id", id).query(QuotationService::map).optional()
                .orElseThrow(() -> ApiException.notFound("Quotation"));
    }

    private Header lock(UUID id) {
        return jdbc.sql("SELECT * FROM quotation WHERE id = :id FOR UPDATE").param("id", id).query(QuotationService::map).optional()
                .orElseThrow(() -> ApiException.notFound("Quotation"));
    }

    List<Item> items(UUID id) {
        return jdbc.sql("SELECT * FROM quotation_item WHERE quotation_id = :id ORDER BY line_no").param("id", id).query((rs, n) -> new Item(Db.uuid(rs, "id"),
                rs.getInt("line_no"), Db.uuid(rs, "service_id"), Db.uuid(rs, "package_id"), rs.getString("description"), rs.getString("billing_type"),
                rs.getBigDecimal("quantity"), rs.getBigDecimal("unit_price"), rs.getBigDecimal("discount_amount"), rs.getBigDecimal("tax_rate"),
                rs.getBigDecimal("line_subtotal"), rs.getBigDecimal("line_tax"), rs.getBigDecimal("line_total"), Db.date(rs, "retainer_start_date"))).list();
    }

    static Header map(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Header(Db.uuid(rs, "id"), rs.getString("number"), Db.uuid(rs, "lead_id"), Db.uuid(rs, "client_id"), rs.getString("title"),
                rs.getString("currency"), Db.date(rs, "issue_date"), Db.date(rs, "valid_until"), rs.getString("status"), rs.getString("discount_type"),
                rs.getBigDecimal("discount_value"), rs.getBigDecimal("subtotal_one_time"), rs.getBigDecimal("subtotal_monthly"),
                rs.getBigDecimal("discount_total"), rs.getBigDecimal("tax_total_one_time"), rs.getBigDecimal("tax_total_monthly"),
                rs.getBigDecimal("total_one_time"), rs.getBigDecimal("total_monthly"), rs.getString("notes"), rs.getString("terms"),
                Db.uuid(rs, "pdf_file_id"), rs.getInt("version"));
    }

    /**
     * The line discount as entered. The document-discount share is not stored on the line (it is in the
     * line subtotal and the document's discount total), so editing, duplicating or converting a document
     * recalculates to the same amounts instead of applying the document discount twice.
     */
    private static BigDecimal lineDiscount(BigDecimal entered) {
        return entered == null ? BigDecimal.ZERO.setScale(2) : entered.setScale(2, java.math.RoundingMode.HALF_UP);
    }
}
