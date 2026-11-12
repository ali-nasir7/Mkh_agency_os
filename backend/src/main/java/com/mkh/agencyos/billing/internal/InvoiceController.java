package com.mkh.agencyos.billing.internal;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.billing.BillingApi;
import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.persistence.Db;
import com.mkh.agencyos.common.security.Perm;
import com.mkh.agencyos.common.web.Csv;
import com.mkh.agencyos.common.web.PageResponse;
import com.mkh.agencyos.common.web.Paging;
import com.mkh.agencyos.documents.DocumentKind;
import com.mkh.agencyos.documents.DocumentRenderer;
import com.mkh.agencyos.files.FileCategory;
import com.mkh.agencyos.files.FileResponses;
import com.mkh.agencyos.files.FileStore;
import com.mkh.agencyos.files.StoredFile;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Invoices, payments and credit notes (MP §6.G). Reading needs FINANCE_VIEW (Founder, Executive);
 * writes need INVOICE_MANAGE / PAYMENT_MANAGE / CREDIT_NOTE_MANAGE, held by Founder and Executive (C-34, docs/05 §3).
 */
@RestController
@RequestMapping("/api/v1/invoices")
class InvoiceController {

    record Row(UUID id, String number, UUID clientId, String clientName, String invoiceType, String currency, String status, LocalDate issueDate,
               LocalDate dueDate, BigDecimal total, BigDecimal amountPaid, BigDecimal balanceDue, BigDecimal totalPkr, Instant createdAt, int version) { }
    record Payment(UUID id, BigDecimal amount, String currency, BigDecimal exchangeRateToPkr, BigDecimal amountPkr, LocalDate paymentDate, String method,
                   String reference, UUID proofFileId, String notes, String recordedByName, Instant recordedAt, Instant voidedAt, String voidReason) { }
    record CreditNote(UUID id, String number, BigDecimal amount, String reason, Instant issuedAt, UUID pdfFileId) { }
    record History(String fromStatus, String toStatus, String changedByName, Instant changedAt, String reason) { }
    record Detail(Row invoice, UUID projectId, UUID retainerId, LocalDate periodStart, LocalDate periodEnd, UUID sourceQuotationId,
                  String discountType, BigDecimal discountValue, BigDecimal subtotal, BigDecimal discountTotal, BigDecimal taxTotal, BigDecimal amountCredited,
                  BigDecimal exchangeRateToPkrAtIssue, String notes, String paymentInstructions, UUID bankAccountId, UUID pdfFileId, String cancelReason,
                  List<InvoiceService.Line> lines, List<Payment> payments, List<CreditNote> creditNotes, List<History> history) { }

    record LineWrite(UUID serviceId, @NotBlank @Size(max = 300) String description, @NotNull @DecimalMin("0.01") BigDecimal quantity,
                     @NotNull @DecimalMin("0") BigDecimal unitPrice, @DecimalMin("0") BigDecimal discountAmount, @DecimalMin("0") BigDecimal taxRate) { }
    record DraftWrite(@NotNull UUID clientId, UUID projectId, @NotNull @Pattern(regexp = "PKR|USD|CAD|AED") String currency,
                      @Pattern(regexp = "AMOUNT|PERCENT") String discountType, @DecimalMin("0") BigDecimal discountValue,
                      @NotEmpty @Size(max = 100) List<@Valid LineWrite> lines, @Size(max = 5000) String notes, @Size(max = 2000) String paymentInstructions,
                      UUID bankAccountId, @Size(max = 20) String number, int version) { }
    record IssueRequest(LocalDate issueDate, LocalDate dueDate, @DecimalMin(value = "0", inclusive = false) BigDecimal exchangeRateToPkr,
                        boolean sendEmail, int version) { }
    record ReasonRequest(@NotBlank @Size(max = 300) String reason) { }
    record PaymentRequest(@NotNull @DecimalMin("0.01") BigDecimal amount, LocalDate paymentDate,
                          @NotNull @Pattern(regexp = "BANK_TRANSFER|CASH|CHEQUE|ONLINE_TRANSFER|OTHER") String method,
                          @Size(max = 120) String reference, @DecimalMin(value = "0", inclusive = false) BigDecimal exchangeRateToPkr,
                          UUID proofFileId, @Size(max = 1000) String notes, boolean sendEmail) { }
    record CreditNoteRequest(@NotNull @DecimalMin("0.01") BigDecimal amount, @NotBlank @Size(max = 500) String reason) { }
    record IdResponse(UUID id) { }

    private static final Map<String, String> SORTS = Map.of("number", "i.number", "issueDate", "i.issue_date", "dueDate", "i.due_date",
            "total", "i.total", "balance", "i.balance_due", "client", "c.name", "createdAt", "i.created_at");

    private static final String SELECT = """
            SELECT i.*, c.name AS client_name, round(i.total * COALESCE(i.exchange_rate_to_pkr_at_issue, 1), 2) AS total_pkr
            FROM invoice i JOIN client c ON c.id = i.client_id""";
    private static final String WHERE = "\n" + """
             WHERE (CAST(:q AS text) IS NULL OR i.number ILIKE :q OR c.name ILIKE :q OR c.company ILIKE :q)
               AND (CAST(:status AS text) IS NULL OR i.status = :status)
               AND (CAST(:client AS uuid) IS NULL OR i.client_id = :client)
               AND (CAST(:type AS text) IS NULL OR i.invoice_type = :type)
               AND (CAST(:from AS date) IS NULL OR i.issue_date >= :from)
               AND (CAST(:to AS date) IS NULL OR i.issue_date <= :to)""";

    private final JdbcClient jdbc;
    private final InvoiceService invoices;
    private final DocumentRenderer renderer;
    private final FileStore files;
    private final AuditTrail audit;

    InvoiceController(JdbcClient jdbc, InvoiceService invoices, DocumentRenderer renderer, FileStore files, AuditTrail audit) {
        this.jdbc = jdbc; this.invoices = invoices; this.renderer = renderer; this.files = files; this.audit = audit;
    }

    @GetMapping
    @PreAuthorize(Perm.HAS + Perm.FINANCE_VIEW + Perm.END)
    @Transactional(readOnly = true)
    PageResponse<Row> list(@RequestParam(required = false) String q, @RequestParam(required = false) String status,
                           @RequestParam(required = false) UUID clientId, @RequestParam(required = false) String type,
                           @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to,
                           @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size, @RequestParam(required = false) String sort) {
        int[] w = Paging.window(page, size);
        String order = Paging.sqlOrder(sort, SORTS, "i.created_at DESC");
        List<Row> rows = bind(jdbc.sql(SELECT + WHERE + " ORDER BY " + order + " LIMIT :limit OFFSET :offset"), q, status, clientId, type, from, to)
                .param("limit", w[1]).param("offset", w[2]).query(InvoiceController::row).list();
        long total = bind(jdbc.sql("SELECT count(*) FROM invoice i JOIN client c ON c.id = i.client_id" + WHERE), q, status, clientId, type, from, to)
                .query(Long.class).single();
        return new PageResponse<>(rows, w[0], w[1], total, (int) Math.ceil(total / (double) w[1]));
    }

    @GetMapping("/export")
    @PreAuthorize(Perm.HAS + Perm.FINANCE_VIEW + Perm.END)
    @Transactional // not read-only: the export is audited
    ResponseEntity<byte[]> export(@RequestParam(required = false) String q, @RequestParam(required = false) String status,
                                  @RequestParam(required = false) UUID clientId, @RequestParam(required = false) String type,
                                  @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to) {
        List<Row> rows = bind(jdbc.sql(SELECT + WHERE + " ORDER BY i.issue_date DESC NULLS LAST, i.created_at DESC LIMIT 50000"), q, status, clientId, type, from, to)
                .query(InvoiceController::row).list();
        audit.record("INVOICES_EXPORTED", "invoice", null, null, Map.of("rows", rows.size()));
        return Csv.download("invoices.csv", List.of("Number", "Client", "Type", "Status", "Issue date", "Due date", "Currency", "Total", "Paid", "Balance", "Total PKR"),
                rows.stream().map(r -> List.<Object>of(n(r.number()), r.clientName(), r.invoiceType(), r.status(), n(r.issueDate()), n(r.dueDate()),
                        r.currency(), r.total(), r.amountPaid(), r.balanceDue(), r.totalPkr())).toList());
    }

    @GetMapping("/{id}")
    @PreAuthorize(Perm.HAS + Perm.FINANCE_VIEW + Perm.END)
    @Transactional(readOnly = true)
    Detail detail(@PathVariable UUID id) {
        return jdbc.sql(SELECT + " WHERE i.id = :id").param("id", id).query((rs, n) -> new Detail(row(rs, n), Db.uuid(rs, "project_id"),
                Db.uuid(rs, "retainer_id"), Db.date(rs, "period_start"), Db.date(rs, "period_end"), Db.uuid(rs, "source_quotation_id"),
                rs.getString("discount_type"), rs.getBigDecimal("discount_value"), rs.getBigDecimal("subtotal"), rs.getBigDecimal("discount_total"),
                rs.getBigDecimal("tax_total"), rs.getBigDecimal("amount_credited"), rs.getBigDecimal("exchange_rate_to_pkr_at_issue"), rs.getString("notes"),
                rs.getString("payment_instructions"), Db.uuid(rs, "bank_account_id"), Db.uuid(rs, "pdf_file_id"), rs.getString("cancel_reason"),
                invoices.lines(id), payments(id), creditNotes(id), history(id))).optional().orElseThrow(() -> ApiException.notFound("Invoice"));
    }

    @PostMapping
    @PreAuthorize(Perm.HAS + Perm.INVOICE_MANAGE + Perm.END)
    @ResponseStatus(HttpStatus.CREATED)
    @org.springframework.transaction.annotation.Transactional
    IdResponse create(@Valid @RequestBody DraftWrite b) {
        UUID id = invoices.createDraft(new BillingApi.NewInvoice(b.clientId(), "MANUAL", null, null, null, null, b.projectId(), b.currency(),
                b.discountType(), b.discountValue(), lines(b.lines()), b.notes()));
        if (b.paymentInstructions() != null || b.bankAccountId() != null) {
            jdbc.sql("UPDATE invoice SET payment_instructions = :pi, bank_account_id = :bank WHERE id = :id")
                    .param("pi", b.paymentInstructions()).param("bank", b.bankAccountId()).param("id", id).update();
        }
        if (b.number() != null && !b.number().isBlank()) invoices.setDraftNumber(id, b.number());
        return new IdResponse(id);
    }

    @PutMapping("/{id}")
    @PreAuthorize(Perm.HAS + Perm.INVOICE_MANAGE + Perm.END)
    @org.springframework.transaction.annotation.Transactional
    void update(@PathVariable UUID id, @Valid @RequestBody DraftWrite b) {
        invoices.updateDraft(id, b.version(), b.clientId(), b.projectId(), b.currency(), b.discountType(), b.discountValue(), lines(b.lines()),
                b.notes(), b.paymentInstructions(), b.bankAccountId());
        invoices.setDraftNumber(id, b.number());
    }

    @DeleteMapping("/{id}")
    @PreAuthorize(Perm.HAS + Perm.INVOICE_MANAGE + Perm.END)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) { invoices.deleteDraft(id); }

    @PostMapping("/{id}/issue")
    @PreAuthorize(Perm.HAS + Perm.INVOICE_MANAGE + Perm.END)
    void issue(@PathVariable UUID id, @Valid @RequestBody IssueRequest b) {
        invoices.issue(id, b.version(), b.issueDate(), b.dueDate(), b.exchangeRateToPkr(), b.sendEmail());
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize(Perm.HAS + Perm.INVOICE_MANAGE + Perm.END)
    void cancel(@PathVariable UUID id, @Valid @RequestBody ReasonRequest b) { invoices.cancel(id, b.reason()); }

    @PostMapping("/{id}/resend")
    @PreAuthorize(Perm.HAS + Perm.INVOICE_MANAGE + Perm.END)
    void resend(@PathVariable UUID id) { invoices.resend(id); }

    @PostMapping(path = "/{id}/payment-proofs", consumes = "multipart/form-data")
    @PreAuthorize(Perm.HAS + Perm.PAYMENT_MANAGE + Perm.END)
    @ResponseStatus(HttpStatus.CREATED)
    StoredFile uploadProof(@PathVariable UUID id, @RequestPart("file") MultipartFile file) throws IOException {
        invoices.header(id);
        try (var in = file.getInputStream()) {
            return files.store(new FileStore.Upload(file.getOriginalFilename(), in, FileCategory.PAYMENT_PROOF, "invoice", id));
        }
    }

    @PostMapping("/{id}/payments")
    @PreAuthorize(Perm.HAS + Perm.PAYMENT_MANAGE + Perm.END)
    @ResponseStatus(HttpStatus.CREATED)
    IdResponse recordPayment(@PathVariable UUID id, @Valid @RequestBody PaymentRequest b) {
        return new IdResponse(invoices.recordPayment(id, b.amount(), b.paymentDate(), b.method(), blank(b.reference()), b.exchangeRateToPkr(),
                b.proofFileId(), blank(b.notes()), b.sendEmail()));
    }

    @PostMapping("/{id}/payments/{paymentId}/void")
    @PreAuthorize(Perm.HAS + Perm.PAYMENT_MANAGE + Perm.END)
    void voidPayment(@PathVariable UUID id, @PathVariable UUID paymentId, @Valid @RequestBody ReasonRequest b) {
        UUID owner = jdbc.sql("SELECT invoice_id FROM payment WHERE id = :p").param("p", paymentId).query(UUID.class).optional()
                .orElseThrow(() -> ApiException.notFound("Payment"));
        if (!owner.equals(id)) throw ApiException.notFound("Payment");
        invoices.voidPayment(paymentId, b.reason());
    }

    @PostMapping("/{id}/credit-notes")
    @PreAuthorize(Perm.HAS + Perm.CREDIT_NOTE_MANAGE + Perm.END)
    @ResponseStatus(HttpStatus.CREATED)
    IdResponse creditNote(@PathVariable UUID id, @Valid @RequestBody CreditNoteRequest b) {
        return new IdResponse(invoices.creditNote(id, b.amount(), b.reason()));
    }

    /** Issued invoices: the stored PDF (what the client received). Drafts: a preview rendered now, marked DRAFT. */
    @GetMapping("/{id}/pdf")
    @PreAuthorize(Perm.HAS + Perm.FINANCE_VIEW + Perm.END)
    @Transactional(readOnly = true)
    ResponseEntity<?> pdf(@PathVariable UUID id) {
        var h = invoices.header(id);
        if (h.pdfFileId() != null) {
            StoredFile f = files.find(h.pdfFileId()).orElseThrow(() -> ApiException.notFound("PDF"));
            ResponseEntity<InputStreamResource> r = FileResponses.attachment(f, files.open(f.id()));
            return r;
        }
        byte[] pdf = renderer.invoice(invoices.sheet(id, DocumentKind.INVOICE));
        return FileResponses.bytes("Invoice-draft-preview.pdf", "application/pdf", pdf);
    }

    @GetMapping("/{id}/payments/{paymentId}/proof")
    @PreAuthorize(Perm.HAS + Perm.FINANCE_VIEW + Perm.END)
    ResponseEntity<InputStreamResource> proof(@PathVariable UUID id, @PathVariable UUID paymentId) {
        UUID fileId = jdbc.sql("SELECT proof_file_id FROM payment WHERE id = :p AND invoice_id = :i").param("p", paymentId).param("i", id)
                .query(UUID.class).optional().orElseThrow(() -> ApiException.notFound("Proof"));
        StoredFile f = files.find(fileId).orElseThrow(() -> ApiException.notFound("Proof"));
        return FileResponses.attachment(f, files.open(fileId));
    }

    @GetMapping("/{id}/credit-notes/{noteId}/pdf")
    @PreAuthorize(Perm.HAS + Perm.FINANCE_VIEW + Perm.END)
    ResponseEntity<InputStreamResource> creditNotePdf(@PathVariable UUID id, @PathVariable UUID noteId) {
        UUID fileId = jdbc.sql("SELECT pdf_file_id FROM credit_note WHERE id = :n AND invoice_id = :i").param("n", noteId).param("i", id)
                .query(UUID.class).optional().orElseThrow(() -> ApiException.notFound("Credit note"));
        StoredFile f = files.find(fileId).orElseThrow(() -> ApiException.notFound("PDF"));
        return FileResponses.attachment(f, files.open(fileId));
    }

    // ---- helpers ---------------------------------------------------------------------------------

    private List<BillingApi.NewLine> lines(List<LineWrite> lines) {
        return lines.stream().map(l -> new BillingApi.NewLine(l.serviceId(), l.description(), l.quantity(), l.unitPrice(),
                l.discountAmount() == null ? BigDecimal.ZERO : l.discountAmount(), l.taxRate(), null)).toList();
    }

    private List<Payment> payments(UUID id) {
        return jdbc.sql("""
                SELECT p.*, u.full_name AS recorded_by_name FROM payment p JOIN app_user u ON u.id = p.recorded_by
                WHERE p.invoice_id = :id ORDER BY p.payment_date, p.recorded_at""").param("id", id)
                .query((rs, n) -> new Payment(Db.uuid(rs, "id"), rs.getBigDecimal("amount"), rs.getString("currency"), rs.getBigDecimal("exchange_rate_to_pkr"),
                        rs.getBigDecimal("amount_pkr"), Db.date(rs, "payment_date"), rs.getString("method"), rs.getString("reference"),
                        Db.uuid(rs, "proof_file_id"), rs.getString("notes"), rs.getString("recorded_by_name"), Db.instant(rs, "recorded_at"),
                        Db.instant(rs, "voided_at"), rs.getString("void_reason"))).list();
    }

    private List<CreditNote> creditNotes(UUID id) {
        return jdbc.sql("SELECT * FROM credit_note WHERE invoice_id = :id ORDER BY issued_at").param("id", id)
                .query((rs, n) -> new CreditNote(Db.uuid(rs, "id"), rs.getString("number"), rs.getBigDecimal("amount"), rs.getString("reason"),
                        Db.instant(rs, "issued_at"), Db.uuid(rs, "pdf_file_id"))).list();
    }

    private List<History> history(UUID id) {
        return jdbc.sql("""
                SELECT h.*, u.full_name FROM invoice_status_history h LEFT JOIN app_user u ON u.id = h.changed_by
                WHERE h.invoice_id = :id ORDER BY h.changed_at""").param("id", id)
                .query((rs, n) -> new History(rs.getString("from_status"), rs.getString("to_status"), rs.getString("full_name"),
                        Db.instant(rs, "changed_at"), rs.getString("reason"))).list();
    }

    private static JdbcClient.StatementSpec bind(JdbcClient.StatementSpec s, String q, String status, UUID client, String type, LocalDate from, LocalDate to) {
        return s.param("q", Db.like(q)).param("status", blank(status)).param("client", client).param("type", blank(type)).param("from", from).param("to", to);
    }

    static Row row(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Row(Db.uuid(rs, "id"), rs.getString("number"), Db.uuid(rs, "client_id"), rs.getString("client_name"), rs.getString("invoice_type"),
                rs.getString("currency"), rs.getString("status"), Db.date(rs, "issue_date"), Db.date(rs, "due_date"), rs.getBigDecimal("total"),
                rs.getBigDecimal("amount_paid"), rs.getBigDecimal("balance_due"), rs.getBigDecimal("total_pkr"), Db.instant(rs, "created_at"), rs.getInt("version"));
    }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s.trim(); }
    private static Object n(Object o) { return o == null ? "" : o; }
}
