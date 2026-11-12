package com.mkh.agencyos.quotations.internal;

import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.persistence.Db;
import com.mkh.agencyos.common.security.Perm;
import com.mkh.agencyos.common.web.PageResponse;
import com.mkh.agencyos.common.web.Paging;
import com.mkh.agencyos.documents.DocumentRenderer;
import com.mkh.agencyos.files.FileResponses;
import com.mkh.agencyos.files.FileStore;
import com.mkh.agencyos.users.UserDirectory;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Quotations (C-05). Founder and Executive draft, send, reject and cancel (QUOTATION_MANAGE). Accepting
 * creates invoices and retainers (QUOTATION_CONVERT: Founder and Executive since C-34, docs/05).
 */
@RestController
@RequestMapping("/api/v1/quotations")
class QuotationController {

    private static final String READ = "hasAnyAuthority('" + Perm.QUOTATION_MANAGE + "','" + Perm.FINANCE_VIEW + "')";

    record Row(UUID id, String number, String title, UUID leadId, UUID clientId, String partyName, String currency, String status, LocalDate issueDate,
               LocalDate validUntil, BigDecimal totalOneTime, BigDecimal totalMonthly, Instant createdAt, int version) { }
    record Created(UUID id, String kind, String code) { }
    record Detail(Row quotation, String discountType, BigDecimal discountValue, BigDecimal subtotalOneTime, BigDecimal subtotalMonthly,
                  BigDecimal discountTotal, BigDecimal taxOneTime, BigDecimal taxMonthly, String notes, String terms, String rejectionReason,
                  UUID pdfFileId, List<QuotationService.Item> items, List<Created> createdRecords) { }

    record ItemWrite(UUID serviceId, UUID packageId, @NotBlank @Size(max = 300) String description, @NotNull @Pattern(regexp = "ONE_TIME|MONTHLY") String billingType,
                     @NotNull @DecimalMin("0.01") BigDecimal quantity, @NotNull @DecimalMin("0") BigDecimal unitPrice, @DecimalMin("0") BigDecimal discountAmount,
                     @DecimalMin("0") @DecimalMax("100") BigDecimal taxRate, LocalDate retainerStartDate) { }
    record Write(UUID leadId, UUID clientId, @NotBlank @Size(max = 200) String title, @NotNull @Pattern(regexp = "PKR|USD|CAD|AED") String currency,
                 @Pattern(regexp = "AMOUNT|PERCENT") String discountType, @DecimalMin("0") BigDecimal discountValue, LocalDate validUntil,
                 @NotEmpty @Size(max = 100) List<@Valid ItemWrite> items, @Size(max = 5000) String notes, @Size(max = 10000) String terms, @Size(max = 20) String number,
                 int version) { }
    record SendRequest(boolean sendEmail, int version) { }
    record RejectRequest(@Size(max = 300) String reason) { }
    record AcceptRequest(boolean createProject, UUID projectManagerId, LocalDate projectStartDate) { }
    record IdResponse(UUID id) { }

    private static final Map<String, String> SORTS = Map.of("number", "q.number", "issueDate", "q.issue_date", "validUntil", "q.valid_until",
            "total", "q.total_one_time", "party", "party_name", "createdAt", "q.created_at");
    private static final String SELECT = """
            SELECT q.*, COALESCE(c.name, l.name) AS party_name FROM quotation q
            LEFT JOIN client c ON c.id = q.client_id LEFT JOIN lead l ON l.id = q.lead_id""";
    private static final String WHERE = "\n" + """
             WHERE (CAST(:q AS text) IS NULL OR q.number ILIKE :q OR q.title ILIKE :q OR c.name ILIKE :q OR l.name ILIKE :q OR l.company ILIKE :q)
               AND (CAST(:status AS text) IS NULL OR q.status = :status)
               AND (CAST(:client AS uuid) IS NULL OR q.client_id = :client)
               AND (CAST(:lead AS uuid) IS NULL OR q.lead_id = :lead)""";

    private final JdbcClient jdbc;
    private final QuotationService quotations;
    private final DocumentRenderer renderer;
    private final FileStore files;
    private final UserDirectory users;

    QuotationController(JdbcClient jdbc, QuotationService quotations, DocumentRenderer renderer, FileStore files, UserDirectory users) {
        this.jdbc = jdbc; this.quotations = quotations; this.renderer = renderer; this.files = files; this.users = users;
    }

    @GetMapping
    @PreAuthorize(READ)
    @Transactional(readOnly = true)
    PageResponse<Row> list(@RequestParam(required = false) String q, @RequestParam(required = false) String status,
                           @RequestParam(required = false) UUID clientId, @RequestParam(required = false) UUID leadId,
                           @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size, @RequestParam(required = false) String sort) {
        int[] w = Paging.window(page, size);
        List<Row> rows = jdbc.sql(SELECT + WHERE + " ORDER BY " + Paging.sqlOrder(sort, SORTS, "q.created_at DESC") + " LIMIT :l OFFSET :o")
                .param("q", Db.like(q)).param("status", status).param("client", clientId).param("lead", leadId).param("l", w[1]).param("o", w[2])
                .query(QuotationController::row).list();
        long total = jdbc.sql("SELECT count(*) FROM quotation q LEFT JOIN client c ON c.id = q.client_id LEFT JOIN lead l ON l.id = q.lead_id" + WHERE)
                .param("q", Db.like(q)).param("status", status).param("client", clientId).param("lead", leadId).query(Long.class).single();
        return new PageResponse<>(rows, w[0], w[1], total, (int) Math.ceil(total / (double) w[1]));
    }

    @GetMapping("/{id}")
    @PreAuthorize(READ)
    @Transactional(readOnly = true)
    Detail detail(@PathVariable UUID id) {
        return jdbc.sql(SELECT + " WHERE q.id = :id").param("id", id).query((rs, n) -> new Detail(row(rs, n), rs.getString("discount_type"),
                rs.getBigDecimal("discount_value"), rs.getBigDecimal("subtotal_one_time"), rs.getBigDecimal("subtotal_monthly"),
                rs.getBigDecimal("discount_total"), rs.getBigDecimal("tax_total_one_time"), rs.getBigDecimal("tax_total_monthly"), rs.getString("notes"),
                rs.getString("terms"), rs.getString("rejection_reason"), Db.uuid(rs, "pdf_file_id"), quotations.items(id), created(id)))
                .optional().orElseThrow(() -> ApiException.notFound("Quotation"));
    }

    @PostMapping
    @PreAuthorize(Perm.HAS + Perm.QUOTATION_MANAGE + Perm.END)
    @ResponseStatus(HttpStatus.CREATED)
    @org.springframework.transaction.annotation.Transactional
    IdResponse create(@Valid @RequestBody Write b) {
        UUID id = quotations.create(draft(b));
        if (b.number() != null && !b.number().isBlank()) quotations.setDraftNumber(id, b.number());
        return new IdResponse(id);
    }

    @PutMapping("/{id}")
    @PreAuthorize(Perm.HAS + Perm.QUOTATION_MANAGE + Perm.END)
    @org.springframework.transaction.annotation.Transactional
    void update(@PathVariable UUID id, @Valid @RequestBody Write b) {
        quotations.update(id, b.version(), draft(b));
        quotations.setDraftNumber(id, b.number());
    }

    @DeleteMapping("/{id}")
    @PreAuthorize(Perm.HAS + Perm.QUOTATION_MANAGE + Perm.END)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) { quotations.deleteDraft(id); }

    @PostMapping("/{id}/duplicate")
    @PreAuthorize(Perm.HAS + Perm.QUOTATION_MANAGE + Perm.END)
    @ResponseStatus(HttpStatus.CREATED)
    IdResponse duplicate(@PathVariable UUID id) { return new IdResponse(quotations.duplicate(id)); }

    @PostMapping("/{id}/send")
    @PreAuthorize(Perm.HAS + Perm.QUOTATION_MANAGE + Perm.END)
    void send(@PathVariable UUID id, @RequestBody SendRequest b) { quotations.send(id, b.version(), b.sendEmail()); }

    @PostMapping("/{id}/reject")
    @PreAuthorize(Perm.HAS + Perm.QUOTATION_MANAGE + Perm.END)
    void reject(@PathVariable UUID id, @Valid @RequestBody RejectRequest b) { quotations.reject(id, b.reason()); }

    @PostMapping("/{id}/cancel")
    @PreAuthorize(Perm.HAS + Perm.QUOTATION_MANAGE + Perm.END)
    void cancel(@PathVariable UUID id) { quotations.cancel(id); }

    @PostMapping("/{id}/accept")
    @PreAuthorize(Perm.HAS + Perm.QUOTATION_CONVERT + Perm.END)
    QuotationService.Conversion accept(@PathVariable UUID id, @RequestBody AcceptRequest b) {
        if (b.createProject() && b.projectManagerId() != null) users.requireActiveEmployee(b.projectManagerId());
        return quotations.acceptAndConvert(id, b.createProject(), b.projectManagerId(), b.projectStartDate());
    }

    /** Sent quotations: the stored PDF the client received. Drafts: a preview rendered now. */
    @GetMapping("/{id}/pdf")
    @PreAuthorize(READ)
    @Transactional(readOnly = true)
    ResponseEntity<?> pdf(@PathVariable UUID id) {
        var h = quotations.header(id);
        if (h.pdfFileId() != null) {
            var f = files.find(h.pdfFileId()).orElseThrow(() -> ApiException.notFound("PDF"));
            return FileResponses.attachment(f, files.open(f.id()));
        }
        return FileResponses.bytes("Quotation-draft-preview.pdf", "application/pdf", renderer.invoice(quotations.sheet(id)));
    }

    private List<Created> created(UUID id) {
        return jdbc.sql("""
                SELECT id, 'INVOICE' AS kind, COALESCE(number, 'Draft') AS code FROM invoice WHERE source_quotation_id = :id
                UNION ALL SELECT id, 'RETAINER', retainer_code FROM retainer WHERE source_quotation_id = :id
                UNION ALL SELECT id, 'PROJECT', project_code FROM project WHERE source_quotation_id = :id""").param("id", id)
                .query((rs, n) -> new Created(Db.uuid(rs, "id"), rs.getString("kind"), rs.getString("code"))).list();
    }

    private static QuotationService.Draft draft(Write b) {
        return new QuotationService.Draft(b.leadId(), b.clientId(), b.title(), b.currency(), b.discountType(), b.discountValue(), b.validUntil(),
                b.items().stream().map(i -> new QuotationService.NewItem(i.serviceId(), i.packageId(), i.description(), i.billingType(), i.quantity(),
                        i.unitPrice(), i.discountAmount(), i.taxRate(), i.retainerStartDate())).toList(), b.notes(), b.terms());
    }

    static Row row(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Row(Db.uuid(rs, "id"), rs.getString("number"), rs.getString("title"), Db.uuid(rs, "lead_id"), Db.uuid(rs, "client_id"),
                rs.getString("party_name"), rs.getString("currency"), rs.getString("status"), Db.date(rs, "issue_date"), Db.date(rs, "valid_until"),
                rs.getBigDecimal("total_one_time"), rs.getBigDecimal("total_monthly"), Db.instant(rs, "created_at"), rs.getInt("version"));
    }
}
