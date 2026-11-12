package com.mkh.agencyos.billing.internal;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.billing.BillingApi;
import com.mkh.agencyos.billing.BillingEvents;
import com.mkh.agencyos.billing.domain.DocumentCalculator;
import com.mkh.agencyos.billing.domain.DocumentDiscount;
import com.mkh.agencyos.billing.domain.DocumentLine;
import com.mkh.agencyos.billing.domain.DocumentTotals;
import com.mkh.agencyos.billing.domain.InvoiceStatus;
import com.mkh.agencyos.billing.domain.InvoiceStatusPolicy;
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
import com.mkh.agencyos.notifications.EmailMessage;
import com.mkh.agencyos.notifications.EmailOutbox;
import com.mkh.agencyos.settings.SettingsApi;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Invoice lifecycle (docs/01 §6.2). Amounts are always recalculated on the server; status is derived by
 * {@link InvoiceStatusPolicy}; every financial write is audited.
 */
@Service
@Transactional
public class InvoiceService implements BillingApi {

    record Header(UUID id, String number, UUID clientId, String type, String currency, String status, LocalDate issueDate, LocalDate dueDate,
                  BigDecimal rateAtIssue, String discountType, BigDecimal discountValue, BigDecimal total, BigDecimal paid, BigDecimal credited,
                  BigDecimal balance, BigDecimal subtotal, BigDecimal discountTotal, BigDecimal taxTotal, UUID bankAccountId, UUID pdfFileId, int version) { }

    record Line(UUID id, int lineNo, UUID serviceId, String description, BigDecimal quantity, BigDecimal unitPrice, BigDecimal discountAmount,
                BigDecimal taxRate, BigDecimal lineSubtotal, BigDecimal lineTax, BigDecimal lineTotal, UUID sourceQuotationItemId) { }

    private final JdbcClient jdbc;
    private final SettingsApi settings;
    private final ClientsApi clients;
    private final AuditTrail audit;
    private final BusinessClock clock;
    private final DocumentRenderer renderer;
    private final FileStore files;
    private final EmailOutbox email;
    private final ApplicationEventPublisher events;

    InvoiceService(JdbcClient jdbc, SettingsApi settings, ClientsApi clients, AuditTrail audit, BusinessClock clock, DocumentRenderer renderer,
                   FileStore files, EmailOutbox email, ApplicationEventPublisher events) {
        this.jdbc = jdbc; this.settings = settings; this.clients = clients; this.audit = audit; this.clock = clock; this.renderer = renderer;
        this.files = files; this.email = email; this.events = events;
    }

    // ---- creation and editing (drafts) -----------------------------------------------------------

    @Override
    public UUID createDraft(NewInvoice inv) {
        clients.find(inv.clientId()).orElseThrow(() -> ApiException.field("clientId", "Client not found."));
        UUID id = Ids.newId();
        jdbc.sql("""
                INSERT INTO invoice (id, client_id, invoice_type, source_quotation_id, retainer_id, period_start, period_end, project_id, currency,
                  discount_type, discount_value, notes, created_by)
                VALUES (:id, :c, :type, :q, :r, :ps, :pe, :p, :cur, :dt, :dv, :notes, :by)""")
                .param("id", id).param("c", inv.clientId()).param("type", inv.invoiceType()).param("q", inv.sourceQuotationId()).param("r", inv.retainerId())
                .param("ps", inv.periodStart()).param("pe", inv.periodEnd()).param("p", inv.projectId()).param("cur", inv.currency())
                .param("dt", inv.discountType()).param("dv", inv.discountValue()).param("notes", inv.notes())
                .param("by", CurrentUsers.optional().map(CurrentUser::id).orElse(null)).update();
        replaceLines(id, inv.currency(), inv.lines(), inv.discountType(), inv.discountValue());
        history(id, null, "DRAFT", null);
        audit.record("INVOICE_DRAFT_CREATED", "invoice", id, null, Map.of("type", inv.invoiceType()));
        return id;
    }

    @Override
    @Transactional(readOnly = true)
    public BigDecimal resolveTaxRate(UUID serviceId, BigDecimal explicit) {
        if (explicit != null) return explicit;
        if (serviceId != null) {
            BigDecimal svc = jdbc.sql("SELECT default_tax_rate FROM service WHERE id = :id").param("id", serviceId).query(BigDecimal.class).optional().orElse(null);
            if (svc != null) return svc;
        }
        return settings.company().defaultTaxRate();
    }

    void updateDraft(UUID id, int version, UUID clientId, UUID projectId, String currency, String discountType, BigDecimal discountValue,
                     List<NewLine> lines, String notes, String paymentInstructions, UUID bankAccountId) {
        Header h = lock(id);
        if (!h.status().equals("DRAFT")) throw ApiException.invalid("INVOICE_ISSUED", "Issued invoices cannot be edited. Cancel it or issue a credit note.");
        Db.requireUpdated(jdbc.sql("""
                UPDATE invoice SET client_id = :c, project_id = :p, currency = :cur, discount_type = :dt, discount_value = :dv, notes = :notes,
                  payment_instructions = :pi, bank_account_id = :bank, version = version + 1 WHERE id = :id AND version = :v""")
                .param("c", clientId).param("p", projectId).param("cur", currency).param("dt", discountType).param("dv", discountValue).param("notes", notes)
                .param("pi", paymentInstructions).param("bank", bankAccountId).param("id", id).param("v", version).update());
        replaceLines(id, currency, lines, discountType, discountValue);
    }

    void deleteDraft(UUID id) {
        Header h = lock(id);
        if (!h.status().equals("DRAFT")) throw ApiException.invalid("INVOICE_ISSUED", "Only drafts can be deleted.");
        jdbc.sql("DELETE FROM invoice_status_history WHERE invoice_id = :id").param("id", id).update();
        jdbc.sql("DELETE FROM invoice WHERE id = :id").param("id", id).update();
        audit.record("INVOICE_DRAFT_DELETED", "invoice", id);
    }

    private void replaceLines(UUID invoiceId, String currency, List<NewLine> lines, String discountType, BigDecimal discountValue) {
        if (lines == null || lines.isEmpty()) throw ApiException.field("lines", "Add at least one line.");
        List<DocumentLine> calc = new ArrayList<>();
        List<BigDecimal> rates = new ArrayList<>();
        for (NewLine l : lines) {
            BigDecimal rate = resolveTaxRate(l.serviceId(), l.taxRate());
            rates.add(rate);
            try {
                calc.add(new DocumentLine(l.quantity(), l.unitPrice(), l.discountAmount(), rate));
            } catch (IllegalArgumentException e) {
                throw ApiException.field("lines", e.getMessage());
            }
        }
        DocumentTotals t;
        try {
            t = DocumentCalculator.calculate(CurrencyCode.valueOf(currency), calc, discount(discountType, discountValue));
        } catch (IllegalArgumentException e) {
            throw ApiException.field("discountValue", e.getMessage());
        }
        jdbc.sql("DELETE FROM invoice_item WHERE invoice_id = :id").param("id", invoiceId).update();
        for (int i = 0; i < lines.size(); i++) {
            NewLine l = lines.get(i);
            DocumentTotals.LineAmounts a = t.lines().get(i);
            jdbc.sql("""
                    INSERT INTO invoice_item (id, invoice_id, line_no, service_id, description, quantity, unit_price, discount_amount, tax_rate,
                      line_subtotal, line_tax, line_total, source_quotation_item_id)
                    VALUES (:id, :inv, :no, :svc, :desc, :qty, :price, :disc, :rate, :sub, :tax, :total, :qi)""")
                    .param("id", Ids.newId()).param("inv", invoiceId).param("no", i + 1).param("svc", l.serviceId()).param("desc", l.description().trim())
                    .param("qty", l.quantity()).param("price", l.unitPrice()).param("disc", lineDiscount(l.discountAmount())).param("rate", rates.get(i))
                    .param("sub", a.lineSubtotal().amount()).param("tax", a.lineTax().amount()).param("total", a.lineTotal().amount())
                    .param("qi", l.sourceQuotationItemId()).update();
        }
        jdbc.sql("""
                UPDATE invoice SET subtotal = :sub, discount_total = :disc, tax_total = :tax, total = :total, balance_due = :total - amount_paid - amount_credited
                WHERE id = :id""").param("sub", t.subtotal().amount()).param("disc", t.discountTotal().amount()).param("tax", t.taxTotal().amount())
                .param("total", t.total().amount()).param("id", invoiceId).update();
    }

    static DocumentDiscount discount(String type, BigDecimal value) {
        if (type == null || value == null || value.signum() == 0) return DocumentDiscount.NONE;
        return new DocumentDiscount(DocumentDiscount.Type.valueOf(type), value);
    }

    /**
     * Sets (or clears, with null/blank) the number a DRAFT will be issued under. The same stored value is shown in the UI,
     * printed on the PDF, used in the file name and kept after issuing; blank means "next number automatically".
     */
    void setDraftNumber(UUID id, String raw) {
        Header h = lock(id);
        if (!h.status().equals("DRAFT")) throw ApiException.invalid("INVOICE_ISSUED", "The number of an issued invoice cannot be changed.");
        String number = raw == null || raw.isBlank() ? null : raw.trim();
        if (number != null && !SettingsApi.DOCUMENT_NUMBER.matcher(number).matches()) {
            throw ApiException.field("number", "Use 1-20 letters, digits, - / _ or . (for example 276 or INV-276).");
        }
        if (number != null && numberTaken(number, id)) throw ApiException.field("number", "Invoice number " + number + " is already used.");
        jdbc.sql("UPDATE invoice SET number = :n WHERE id = :id").param("n", number).param("id", id).update();
    }

    private boolean numberTaken(String number, UUID except) {
        return jdbc.sql("SELECT count(*) FROM invoice WHERE lower(number) = lower(:n) AND id <> :id").param("n", number).param("id", except)
                .query(Long.class).single() > 0;
    }

    /** The counter's next value, skipping any number already taken by hand (drafts hold their chosen number). */
    private String nextFreeNumber(UUID id) {
        for (int i = 0; i < 10_000; i++) {
            String n = settings.nextNumber("INVOICE");
            if (!numberTaken(n, id)) return n;
        }
        throw new IllegalStateException("No free invoice number found");
    }

    // ---- issuing ---------------------------------------------------------------------------------

    /** Keeps the draft's chosen number or assigns the next free one, freezes the lines, renders and stores the PDF, emails the client (if requested). */
    void issue(UUID id, int version, LocalDate issueDate, LocalDate dueDate, BigDecimal rateToPkr, boolean sendEmail) {
        Header h = lock(id);
        if (!h.status().equals("DRAFT")) throw ApiException.invalid("ALREADY_ISSUED", "This invoice was already issued.");
        if (h.version() != version) throw ApiException.conflict("STALE_VERSION", "Someone else changed this invoice. Reload it and try again.");
        if (h.total().signum() <= 0) throw ApiException.invalid("ZERO_TOTAL", "An invoice must have a total above zero.");
        LocalDate issue = issueDate == null ? clock.today() : issueDate;
        LocalDate due = dueDate == null ? issue.plusDays(settings.company().invoiceDueDays()) : dueDate;
        if (due.isBefore(issue)) throw ApiException.field("dueDate", "The due date is before the issue date.");
        BigDecimal rate = h.currency().equals("PKR") ? BigDecimal.ONE : rateToPkr;
        if (rate == null || rate.signum() <= 0) throw ApiException.field("exchangeRateToPkr", "Enter the PKR exchange rate for " + h.currency() + " on the issue date (P-07).");
        UUID bank = h.bankAccountId() != null ? h.bankAccountId() : settings.defaultBank(CurrencyCode.valueOf(h.currency())).map(SettingsApi.BankDetails::id).orElse(null);
        String number = h.number() != null ? h.number() : nextFreeNumber(id);
        if (h.number() != null) settings.reserveNumber("INVOICE", number);
        jdbc.sql("""
                UPDATE invoice SET number = :n, issue_date = :issue, due_date = :due, exchange_rate_to_pkr_at_issue = :rate, bank_account_id = :bank,
                  status = 'ISSUED', issued_at = now(), issued_by = :by, version = version + 1 WHERE id = :id""")
                .param("n", number).param("issue", issue).param("due", due).param("rate", rate).param("bank", bank)
                .param("by", CurrentUsers.require().id()).param("id", id).update();
        history(id, "DRAFT", "ISSUED", null);
        // status may be OVERDUE immediately if the due date is already past
        refreshStatus(id);
        byte[] pdf = renderer.invoice(sheet(id, DocumentKind.INVOICE));
        var stored = files.storeGenerated("Invoice-" + number + ".pdf", "application/pdf", pdf, FileCategory.GENERATED_PDF, "invoice", id);
        jdbc.sql("UPDATE invoice SET pdf_file_id = :f WHERE id = :id").param("f", stored.id()).param("id", id).update();
        audit.record("INVOICE_ISSUED", "invoice", id, null, Map.of("number", number, "total", h.total().toPlainString(), "currency", h.currency()));
        events.publishEvent(new BillingEvents.InvoiceIssued(id, h.clientId(), number));
        if (sendEmail) emailClient(id, "invoice-issued", "issued");
    }

    void cancel(UUID id, String reason) {
        if (reason == null || reason.isBlank()) throw ApiException.field("reason", "Give a reason for cancelling.");
        Header h = lock(id);
        try {
            InvoiceStatusPolicy.checkCancel(InvoiceStatus.valueOf(h.status()), money(h.paid(), h), money(h.credited(), h));
        } catch (IllegalStateException e) {
            throw ApiException.invalid("CANNOT_CANCEL", e.getMessage());
        }
        jdbc.sql("UPDATE invoice SET status = 'CANCELLED', cancelled_at = now(), cancelled_by = :by, cancel_reason = :r, version = version + 1 WHERE id = :id")
                .param("by", CurrentUsers.require().id()).param("r", reason.trim()).param("id", id).update();
        history(id, h.status(), "CANCELLED", reason);
        audit.record("INVOICE_CANCELLED", "invoice", id, Map.of("status", h.status()), Map.of("reason", reason));
    }

    /** Sends the issued invoice email again (new idempotency key per request). */
    void resend(UUID id) {
        Header h = header(id);
        if (h.status().equals("DRAFT") || h.status().equals("CANCELLED")) throw ApiException.invalid("NOT_ISSUED", "Only issued invoices can be sent.");
        var client = clients.find(h.clientId()).orElseThrow();
        if (client.email() == null || client.email().isBlank()) throw ApiException.invalid("NO_CLIENT_EMAIL", "This client has no email address.");
        email.enqueue(new EmailMessage("invoice-issued", client.email(), Map.of("clientName", client.name(), "number", h.number(),
                "total", MoneyText.format(money(h.total(), h)), "dueDate", MoneyText.date(h.dueDate()), "balance", MoneyText.format(money(h.balance(), h))),
                "invoice-resent:" + id + ":" + Ids.newId(), false, "invoice", id).withAttachment(h.pdfFileId()));
        audit.record("INVOICE_RESENT", "invoice", id);
    }

    // ---- payments --------------------------------------------------------------------------------

    UUID recordPayment(UUID invoiceId, BigDecimal amount, LocalDate paymentDate, String method, String reference, BigDecimal rateToPkr,
                       UUID proofFileId, String notes, boolean sendEmail) {
        Header h = lock(invoiceId);
        Money payment = Money.of(amount, CurrencyCode.valueOf(h.currency()));
        try {
            InvoiceStatusPolicy.checkPayment(InvoiceStatus.valueOf(h.status()), money(h.balance(), h), payment);
        } catch (IllegalStateException | IllegalArgumentException e) {
            throw ApiException.field("amount", e.getMessage());
        }
        LocalDate date = paymentDate == null ? clock.today() : paymentDate;
        if (date.isAfter(clock.today())) throw ApiException.field("paymentDate", "The payment date cannot be in the future.");
        BigDecimal rate = h.currency().equals("PKR") ? BigDecimal.ONE : rateToPkr;
        if (rate == null || rate.signum() <= 0) throw ApiException.field("exchangeRateToPkr", "Enter the PKR rate used for this payment (C-06).");
        if (proofFileId != null) {
            files.find(proofFileId).filter(f -> f.category() == FileCategory.PAYMENT_PROOF && invoiceId.equals(f.ownerEntityId()))
                    .orElseThrow(() -> ApiException.field("proofFileId", "Upload the proof for this invoice first."));
        }
        UUID id = Ids.newId();
        BigDecimal pkr = payment.amount().multiply(rate).setScale(2, RoundingMode.HALF_UP);
        jdbc.sql("""
                INSERT INTO payment (id, invoice_id, amount, currency, exchange_rate_to_pkr, amount_pkr, payment_date, method, reference, proof_file_id, notes, recorded_by)
                VALUES (:id, :inv, :amt, :cur, :rate, :pkr, :date, :method, :ref, :proof, :notes, :by)""")
                .param("id", id).param("inv", invoiceId).param("amt", payment.amount()).param("cur", h.currency()).param("rate", rate).param("pkr", pkr)
                .param("date", date).param("method", method).param("ref", reference).param("proof", proofFileId).param("notes", notes)
                .param("by", CurrentUsers.require().id()).update();
        jdbc.sql("UPDATE invoice SET amount_paid = amount_paid + :a, balance_due = balance_due - :a, version = version + 1 WHERE id = :id")
                .param("a", payment.amount()).param("id", invoiceId).update();
        refreshStatus(invoiceId);
        audit.record("PAYMENT_RECORDED", "invoice", invoiceId, null, Map.of("paymentId", id.toString(), "amount", payment.amount().toPlainString(),
                "currency", h.currency(), "rate", rate.toPlainString(), "method", method));
        audit.activity("invoice", invoiceId, "PAYMENT_RECORDED", Map.of("amount", payment.amount().toPlainString()));
        events.publishEvent(new BillingEvents.PaymentRecorded(id, invoiceId, h.clientId(), h.type(), payment.amount(), h.currency(), rate, date));
        if (sendEmail) {
            Header after = header(invoiceId);
            clients.find(h.clientId()).filter(c -> c.email() != null).ifPresent(c -> email.enqueue(new EmailMessage("payment-recorded", c.email(),
                    Map.of("clientName", c.name(), "amount", MoneyText.format(payment), "number", h.number(), "paymentDate", MoneyText.date(date),
                            "balance", MoneyText.format(money(after.balance(), after))), "payment-recorded:" + id, false, "invoice", invoiceId)));
        }
        return id;
    }

    void voidPayment(UUID paymentId, String reason) {
        if (reason == null || reason.isBlank()) throw ApiException.field("reason", "Give a reason for voiding.");
        record P(UUID invoiceId, BigDecimal amount, boolean voided) { }
        P p = jdbc.sql("SELECT invoice_id, amount, voided_at IS NOT NULL FROM payment WHERE id = :id").param("id", paymentId)
                .query((rs, n) -> new P(rs.getObject(1, UUID.class), rs.getBigDecimal(2), rs.getBoolean(3))).optional().orElseThrow(() -> ApiException.notFound("Payment"));
        if (p.voided()) throw ApiException.invalid("ALREADY_VOIDED", "This payment was already voided.");
        Header h = lock(p.invoiceId());
        jdbc.sql("UPDATE payment SET voided_at = now(), voided_by = :by, void_reason = :r WHERE id = :id")
                .param("by", CurrentUsers.require().id()).param("r", reason.trim()).param("id", paymentId).update();
        String reopened = h.status().equals("PAID") ? "ISSUED" : h.status();
        jdbc.sql("UPDATE invoice SET amount_paid = amount_paid - :a, balance_due = balance_due + :a, status = :s, version = version + 1 WHERE id = :id")
                .param("a", p.amount()).param("s", reopened).param("id", p.invoiceId()).update();
        refreshStatus(p.invoiceId());
        audit.record("PAYMENT_VOIDED", "invoice", p.invoiceId(), Map.of("paymentId", paymentId.toString(), "amount", p.amount().toPlainString()), Map.of("reason", reason));
        events.publishEvent(new BillingEvents.PaymentVoided(paymentId, p.invoiceId()));
    }

    // ---- credit notes ----------------------------------------------------------------------------

    UUID creditNote(UUID invoiceId, BigDecimal amount, String reason) {
        if (reason == null || reason.isBlank()) throw ApiException.field("reason", "Give a reason for the credit note.");
        Header h = lock(invoiceId);
        if (h.status().equals("DRAFT") || h.status().equals("CANCELLED")) throw ApiException.invalid("NOT_ISSUED", "Credit notes apply to issued invoices.");
        if (amount == null || amount.signum() <= 0) throw ApiException.field("amount", "Enter an amount above zero.");
        if (amount.compareTo(h.balance()) > 0) throw ApiException.field("amount", "A credit note cannot exceed the outstanding balance (" + MoneyText.format(money(h.balance(), h)) + ").");
        UUID id = Ids.newId();
        String number = settings.nextNumber("CREDIT_NOTE");
        BigDecimal rate = h.currency().equals("PKR") ? BigDecimal.ONE : h.rateAtIssue();
        jdbc.sql("INSERT INTO credit_note (id, number, invoice_id, amount, currency, exchange_rate_to_pkr, reason, issued_by) VALUES (:id, :n, :inv, :a, :c, :r, :reason, :by)")
                .param("id", id).param("n", number).param("inv", invoiceId).param("a", amount).param("c", h.currency()).param("r", rate)
                .param("reason", reason.trim()).param("by", CurrentUsers.require().id()).update();
        jdbc.sql("UPDATE invoice SET amount_credited = amount_credited + :a, balance_due = balance_due - :a, version = version + 1 WHERE id = :id")
                .param("a", amount).param("id", invoiceId).update();
        refreshStatus(invoiceId);
        var client = clients.find(h.clientId()).orElseThrow();
        byte[] pdf = renderer.invoice(new InvoiceSheet(DocumentKind.CREDIT_NOTE, number, clock.today(), null, client.documentLine1(), client.documentLine2(),
                List.of("Credit against invoice " + h.number(), reason.trim()),
                List.of(new InvoiceSheet.TotalBox("Credit", MoneyText.format(Money.of(amount, CurrencyCode.valueOf(h.currency()))))), clock.today().getYear()));
        var stored = files.storeGenerated("Credit-Note-" + number + ".pdf", "application/pdf", pdf, FileCategory.GENERATED_PDF, "credit_note", id);
        jdbc.sql("UPDATE credit_note SET pdf_file_id = :f WHERE id = :id").param("f", stored.id()).param("id", id).update();
        audit.record("CREDIT_NOTE_ISSUED", "invoice", invoiceId, null, Map.of("number", number, "amount", amount.toPlainString()));
        return id;
    }

    // ---- status and overdue ----------------------------------------------------------------------

    void refreshStatus(UUID id) {
        Header h = header(id);
        InvoiceStatus next = InvoiceStatusPolicy.derive(InvoiceStatus.valueOf(h.status()), money(h.total(), h), money(h.paid(), h), money(h.credited(), h),
                h.dueDate(), clock.today());
        if (!next.name().equals(h.status())) {
            jdbc.sql("UPDATE invoice SET status = :s WHERE id = :id").param("s", next.name()).param("id", id).update();
            history(id, h.status(), next.name(), null);
        }
    }

    /** Daily: marks past-due invoices OVERDUE and emails the client once (A-06). */
    int markOverdue() {
        List<UUID> ids = jdbc.sql("SELECT id FROM invoice WHERE status IN ('ISSUED','PARTIALLY_PAID') AND due_date < :today FOR UPDATE SKIP LOCKED")
                .param("today", clock.today()).query(UUID.class).list();
        for (UUID id : ids) {
            refreshStatus(id);
            emailClient(id, "invoice-overdue", "overdue");
        }
        return ids.size();
    }

    // ---- documents -------------------------------------------------------------------------------

    InvoiceSheet sheet(UUID id, DocumentKind kind) {
        Header h = header(id);
        var client = clients.find(h.clientId()).orElseThrow();
        List<String> items = lines(id).stream().map(l -> (l.quantity().compareTo(BigDecimal.ONE) == 0 ? "" : l.quantity().stripTrailingZeros().toPlainString() + " × ")
                + l.description()).toList();
        CurrencyCode cur = CurrencyCode.valueOf(h.currency());
        List<InvoiceSheet.TotalBox> boxes = new ArrayList<>();
        boolean paidOrCredited = h.paid().signum() > 0 || h.credited().signum() > 0;
        if (h.discountTotal().signum() > 0) boxes.add(new InvoiceSheet.TotalBox("Discount", MoneyText.format(Money.of(h.discountTotal(), cur))));
        if (h.taxTotal().signum() > 0) boxes.add(new InvoiceSheet.TotalBox("Tax", MoneyText.format(Money.of(h.taxTotal(), cur))));
        boxes.add(new InvoiceSheet.TotalBox("TOTAL", MoneyText.format(Money.of(h.total(), cur))));
        if (h.paid().signum() > 0) boxes.add(new InvoiceSheet.TotalBox("Paid", MoneyText.format(Money.of(h.paid(), cur))));
        if (paidOrCredited) boxes.add(new InvoiceSheet.TotalBox("Balance", MoneyText.format(Money.of(h.balance(), cur))));
        if (boxes.size() > 4) boxes.removeIf(b -> b.label().equals("Paid"));
        if (boxes.size() > 4) boxes.removeIf(b -> b.label().equals("Discount"));
        LocalDate issue = h.issueDate() == null ? clock.today() : h.issueDate();
        return new InvoiceSheet(kind, h.number() == null ? "DRAFT" : h.number(), issue, h.dueDate(), client.documentLine1(), client.documentLine2(),
                items, boxes, issue.getYear());
    }

    private void emailClient(UUID invoiceId, String template, String event) {
        Header h = header(invoiceId);
        clients.find(h.clientId()).filter(c -> c.email() != null && !c.email().isBlank()).ifPresent(c -> email.enqueue(new EmailMessage(template, c.email(),
                Map.of("clientName", c.name(), "number", h.number(), "total", MoneyText.format(money(h.total(), h)),
                        "dueDate", h.dueDate() == null ? "" : MoneyText.date(h.dueDate()), "balance", MoneyText.format(money(h.balance(), h))),
                "invoice-" + event + ":" + invoiceId, false, "invoice", invoiceId).withAttachment(h.pdfFileId())));
    }

    // ---- reads -----------------------------------------------------------------------------------

    Header header(UUID id) {
        return jdbc.sql("SELECT * FROM invoice WHERE id = :id").param("id", id).query(InvoiceService::mapHeader).optional().orElseThrow(() -> ApiException.notFound("Invoice"));
    }

    private Header lock(UUID id) {
        return jdbc.sql("SELECT * FROM invoice WHERE id = :id FOR UPDATE").param("id", id).query(InvoiceService::mapHeader).optional().orElseThrow(() -> ApiException.notFound("Invoice"));
    }

    List<Line> lines(UUID id) {
        return jdbc.sql("SELECT * FROM invoice_item WHERE invoice_id = :id ORDER BY line_no").param("id", id).query((rs, n) -> new Line(Db.uuid(rs, "id"),
                rs.getInt("line_no"), Db.uuid(rs, "service_id"), rs.getString("description"), rs.getBigDecimal("quantity"), rs.getBigDecimal("unit_price"),
                rs.getBigDecimal("discount_amount"), rs.getBigDecimal("tax_rate"), rs.getBigDecimal("line_subtotal"), rs.getBigDecimal("line_tax"),
                rs.getBigDecimal("line_total"), Db.uuid(rs, "source_quotation_item_id"))).list();
    }

    private void history(UUID id, String from, String to, String reason) {
        jdbc.sql("INSERT INTO invoice_status_history (id, invoice_id, from_status, to_status, changed_by, reason) VALUES (:hid, :id, :f, :t, :by, :r)")
                .param("hid", Ids.newId()).param("id", id).param("f", from).param("t", to).param("by", CurrentUsers.optional().map(CurrentUser::id).orElse(null))
                .param("r", reason).update();
    }

    private static Money money(BigDecimal v, Header h) { return Money.of(v, CurrencyCode.valueOf(h.currency())); }

    static Header mapHeader(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Header(Db.uuid(rs, "id"), rs.getString("number"), Db.uuid(rs, "client_id"), rs.getString("invoice_type"), rs.getString("currency"),
                rs.getString("status"), Db.date(rs, "issue_date"), Db.date(rs, "due_date"), rs.getBigDecimal("exchange_rate_to_pkr_at_issue"),
                rs.getString("discount_type"), rs.getBigDecimal("discount_value"), rs.getBigDecimal("total"), rs.getBigDecimal("amount_paid"),
                rs.getBigDecimal("amount_credited"), rs.getBigDecimal("balance_due"), rs.getBigDecimal("subtotal"), rs.getBigDecimal("discount_total"),
                rs.getBigDecimal("tax_total"), Db.uuid(rs, "bank_account_id"), Db.uuid(rs, "pdf_file_id"), rs.getInt("version"));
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
