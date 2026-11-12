package com.mkh.agencyos.finance.internal;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.ids.Ids;
import com.mkh.agencyos.common.persistence.Db;
import com.mkh.agencyos.common.security.CurrentUser;
import com.mkh.agencyos.common.security.CurrentUsers;
import com.mkh.agencyos.common.security.Perm;
import com.mkh.agencyos.common.time.BusinessClock;
import com.mkh.agencyos.common.web.Csv;
import com.mkh.agencyos.common.web.PageResponse;
import com.mkh.agencyos.common.web.Paging;
import com.mkh.agencyos.files.FileCategory;
import com.mkh.agencyos.files.FileResponses;
import com.mkh.agencyos.files.FileStore;
import com.mkh.agencyos.files.StoredFile;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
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
 * Expenses (MP §6.K, P-13). Recorded by holders of EXPENSE_MANAGE (Founder and Executive, C-34); approval stays Founder-only (A-29).
 * A recorder who also holds EXPENSE_APPROVE records it approved; otherwise it waits for approval.
 * Only APPROVED expenses count in reports. FINANCE_VIEW can read.
 */
@RestController
@RequestMapping("/api/v1/expenses")
@Transactional
class ExpenseController {

    private static final String READ = "hasAnyAuthority('" + Perm.FINANCE_VIEW + "','" + Perm.EXPENSE_MANAGE + "')";

    record Row(UUID id, UUID categoryId, String categoryName, LocalDate expenseDate, BigDecimal amount, String currency, BigDecimal exchangeRateToPkr,
               BigDecimal amountPkr, String paymentMethod, String vendor, String description, UUID receiptFileId, String status, UUID createdBy,
               String createdByName, String approvedByName, Instant approvedAt, String rejectionReason, Instant createdAt, int version) { }
    record Write(@NotNull UUID categoryId, @NotNull LocalDate expenseDate, @NotNull @DecimalMin("0.01") BigDecimal amount,
                 @NotNull @Pattern(regexp = "PKR|USD|CAD|AED") String currency, @DecimalMin(value = "0", inclusive = false) BigDecimal exchangeRateToPkr,
                 @NotNull @Pattern(regexp = "BANK_TRANSFER|CASH|CHEQUE|CARD|ONLINE_TRANSFER|OTHER") String paymentMethod, @Size(max = 160) String vendor,
                 @NotBlank @Size(max = 1000) String description, UUID receiptFileId, int version) { }
    record RejectRequest(@NotBlank @Size(max = 300) String reason) { }
    record IdResponse(UUID id) { }

    private static final Map<String, String> SORTS = Map.of("date", "e.expense_date", "amount", "e.amount_pkr", "category", "ec.name", "status", "e.status");
    private static final String SELECT = """
            SELECT e.*, ec.name AS category_name, cu.full_name AS created_by_name, au.full_name AS approved_by_name
            FROM expense e JOIN expense_category ec ON ec.id = e.category_id JOIN app_user cu ON cu.id = e.created_by
            LEFT JOIN app_user au ON au.id = e.approved_by""";
    private static final String WHERE = "\n" + """
             WHERE (CAST(:q AS text) IS NULL OR e.description ILIKE :q OR e.vendor ILIKE :q)
               AND (CAST(:status AS text) IS NULL OR e.status = :status)
               AND (CAST(:category AS uuid) IS NULL OR e.category_id = :category)
               AND (CAST(:from AS date) IS NULL OR e.expense_date >= :from)
               AND (CAST(:to AS date) IS NULL OR e.expense_date <= :to)""";

    private final JdbcClient jdbc;
    private final FileStore files;
    private final AuditTrail audit;
    private final BusinessClock clock;

    ExpenseController(JdbcClient jdbc, FileStore files, AuditTrail audit, BusinessClock clock) {
        this.jdbc = jdbc; this.files = files; this.audit = audit; this.clock = clock;
    }

    @GetMapping
    @PreAuthorize(READ)
    @Transactional(readOnly = true)
    PageResponse<Row> list(@RequestParam(required = false) String q, @RequestParam(required = false) String status, @RequestParam(required = false) UUID categoryId,
                           @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to,
                           @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size, @RequestParam(required = false) String sort) {
        int[] w = Paging.window(page, size);
        List<Row> rows = bind(jdbc.sql(SELECT + WHERE + " ORDER BY " + Paging.sqlOrder(sort, SORTS, "e.expense_date DESC, e.created_at DESC") + " LIMIT :l OFFSET :o"),
                q, status, categoryId, from, to).param("l", w[1]).param("o", w[2]).query(ExpenseController::row).list();
        long total = bind(jdbc.sql("SELECT count(*) FROM expense e JOIN expense_category ec ON ec.id = e.category_id" + WHERE), q, status, categoryId, from, to)
                .query(Long.class).single();
        return new PageResponse<>(rows, w[0], w[1], total, (int) Math.ceil(total / (double) w[1]));
    }

    @GetMapping("/export")
    @PreAuthorize(READ)
    @Transactional // not read-only: the export is audited
    ResponseEntity<byte[]> export(@RequestParam(required = false) String q, @RequestParam(required = false) String status, @RequestParam(required = false) UUID categoryId,
                                  @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to) {
        List<Row> rows = bind(jdbc.sql(SELECT + WHERE + " ORDER BY e.expense_date DESC LIMIT 50000"), q, status, categoryId, from, to).query(ExpenseController::row).list();
        audit.record("EXPENSES_EXPORTED", "expense", null, null, Map.of("rows", rows.size()));
        return Csv.download("expenses.csv", List.of("Date", "Category", "Description", "Vendor", "Method", "Currency", "Amount", "Rate to PKR", "Amount PKR", "Status"),
                rows.stream().map(r -> List.<Object>of(r.expenseDate(), r.categoryName(), r.description(), r.vendor() == null ? "" : r.vendor(), r.paymentMethod(),
                        r.currency(), r.amount(), r.exchangeRateToPkr(), r.amountPkr(), r.status())).toList());
    }

    @GetMapping("/{id}")
    @PreAuthorize(READ)
    @Transactional(readOnly = true)
    Row detail(@PathVariable UUID id) { return find(id); }

    @PostMapping(path = "/receipts", consumes = "multipart/form-data")
    @PreAuthorize(Perm.HAS + Perm.EXPENSE_MANAGE + Perm.END)
    @ResponseStatus(HttpStatus.CREATED)
    StoredFile uploadReceipt(@RequestPart("file") MultipartFile file) throws IOException {
        try (var in = file.getInputStream()) {
            // owner is set when the expense is saved; receipts never attached are purged after 2 days (FileMaintenance)
            return files.store(new FileStore.Upload(file.getOriginalFilename(), in, FileCategory.EXPENSE_RECEIPT, "expense", null));
        }
    }

    @PostMapping
    @PreAuthorize(Perm.HAS + Perm.EXPENSE_MANAGE + Perm.END)
    @ResponseStatus(HttpStatus.CREATED)
    IdResponse create(@Valid @RequestBody Write b) {
        CurrentUser me = CurrentUsers.require();
        BigDecimal rate = rate(b);
        validate(b);
        UUID id = Ids.newId();
        boolean approve = me.can(Perm.EXPENSE_APPROVE);
        jdbc.sql("""
                INSERT INTO expense (id, category_id, expense_date, amount, currency, exchange_rate_to_pkr, amount_pkr, payment_method, vendor, description,
                  receipt_file_id, status, created_by, approved_by, approved_at)
                VALUES (:id, :cat, :date, :amt, :cur, :rate, :pkr, :method, :vendor, :desc, :receipt, :status, :by, :ab, :at)""")
                .param("id", id).param("cat", b.categoryId()).param("date", b.expenseDate()).param("amt", b.amount()).param("cur", b.currency())
                .param("rate", rate).param("pkr", b.amount().multiply(rate).setScale(2, RoundingMode.HALF_UP)).param("method", b.paymentMethod())
                .param("vendor", blank(b.vendor())).param("desc", b.description().trim()).param("receipt", b.receiptFileId())
                .param("status", approve ? "APPROVED" : "SUBMITTED").param("by", me.id()).param("ab", approve ? me.id() : null)
                .param("at", approve ? java.sql.Timestamp.from(clock.now()) : null).update();
        attachReceipt(b.receiptFileId(), id);
        audit.record("EXPENSE_RECORDED", "expense", id, null, Map.of("amount", b.amount().toPlainString(), "currency", b.currency(), "status", approve ? "APPROVED" : "SUBMITTED"));
        return new IdResponse(id);
    }

    /** Editable while SUBMITTED by its author, or any time by an approver (changes are audited). */
    @PutMapping("/{id}")
    @PreAuthorize(Perm.HAS + Perm.EXPENSE_MANAGE + Perm.END)
    void update(@PathVariable UUID id, @Valid @RequestBody Write b) {
        CurrentUser me = CurrentUsers.require();
        Row r = find(id);
        if (!me.can(Perm.EXPENSE_APPROVE) && (!r.status().equals("SUBMITTED") || !r.createdBy().equals(me.id()))) throw ApiException.forbidden();
        BigDecimal rate = rate(b);
        validate(b);
        Db.requireUpdated(jdbc.sql("""
                UPDATE expense SET category_id = :cat, expense_date = :date, amount = :amt, currency = :cur, exchange_rate_to_pkr = :rate, amount_pkr = :pkr,
                  payment_method = :method, vendor = :vendor, description = :desc, receipt_file_id = :receipt, version = version + 1
                WHERE id = :id AND version = :v""")
                .param("cat", b.categoryId()).param("date", b.expenseDate()).param("amt", b.amount()).param("cur", b.currency()).param("rate", rate)
                .param("pkr", b.amount().multiply(rate).setScale(2, RoundingMode.HALF_UP)).param("method", b.paymentMethod()).param("vendor", blank(b.vendor()))
                .param("desc", b.description().trim()).param("receipt", b.receiptFileId()).param("id", id).param("v", b.version()).update());
        attachReceipt(b.receiptFileId(), id);
        audit.record("EXPENSE_UPDATED", "expense", id, Map.of("amount", r.amount().toPlainString(), "currency", r.currency(), "date", r.expenseDate().toString()),
                Map.of("amount", b.amount().toPlainString(), "currency", b.currency(), "date", b.expenseDate().toString()));
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize(Perm.HAS + Perm.EXPENSE_APPROVE + Perm.END)
    void approve(@PathVariable UUID id) {
        Db.requireFound(jdbc.sql("UPDATE expense SET status = 'APPROVED', approved_by = :by, approved_at = now(), version = version + 1 WHERE id = :id AND status = 'SUBMITTED'")
                .param("by", CurrentUsers.require().id()).param("id", id).update(), "Submitted expense");
        audit.record("EXPENSE_APPROVED", "expense", id);
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize(Perm.HAS + Perm.EXPENSE_APPROVE + Perm.END)
    void reject(@PathVariable UUID id, @Valid @RequestBody RejectRequest b) {
        Db.requireFound(jdbc.sql("""
                UPDATE expense SET status = 'REJECTED', approved_by = :by, approved_at = now(), rejection_reason = :r, version = version + 1
                WHERE id = :id AND status = 'SUBMITTED'""").param("by", CurrentUsers.require().id()).param("r", b.reason().trim()).param("id", id).update(),
                "Submitted expense");
        audit.record("EXPENSE_REJECTED", "expense", id, null, Map.of("reason", b.reason()));
    }

    @GetMapping("/{id}/receipt")
    @PreAuthorize(READ)
    ResponseEntity<InputStreamResource> receipt(@PathVariable UUID id) {
        Row r = find(id);
        if (r.receiptFileId() == null) throw ApiException.notFound("Receipt");
        StoredFile f = files.find(r.receiptFileId()).orElseThrow(() -> ApiException.notFound("Receipt"));
        return FileResponses.attachment(f, files.open(f.id()));
    }

    private void validate(Write b) {
        if (b.expenseDate().isAfter(clock.today())) throw ApiException.field("expenseDate", "The expense date cannot be in the future.");
        boolean active = jdbc.sql("SELECT EXISTS (SELECT 1 FROM expense_category WHERE id = :id AND active)").param("id", b.categoryId()).query(Boolean.class).single();
        if (!active) throw ApiException.field("categoryId", "Choose an active category.");
        if (b.receiptFileId() != null) {
            files.find(b.receiptFileId()).filter(f -> f.category() == FileCategory.EXPENSE_RECEIPT)
                    .orElseThrow(() -> ApiException.field("receiptFileId", "Upload the receipt first."));
        }
    }

    private static BigDecimal rate(Write b) {
        if (b.currency().equals("PKR")) return BigDecimal.ONE;
        if (b.exchangeRateToPkr() == null) throw ApiException.field("exchangeRateToPkr", "Enter the PKR rate used for this expense (C-06).");
        return b.exchangeRateToPkr();
    }

    private void attachReceipt(UUID fileId, UUID expenseId) {
        if (fileId == null) return;
        jdbc.sql("UPDATE uploaded_file SET owner_entity_id = :e WHERE id = :f AND owner_entity_type = 'expense' AND (owner_entity_id IS NULL OR owner_entity_id = :e)")
                .param("e", expenseId).param("f", fileId).update();
    }

    private Row find(UUID id) {
        return jdbc.sql(SELECT + " WHERE e.id = :id").param("id", id).query(ExpenseController::row).optional().orElseThrow(() -> ApiException.notFound("Expense"));
    }

    private static JdbcClient.StatementSpec bind(JdbcClient.StatementSpec s, String q, String status, UUID category, LocalDate from, LocalDate to) {
        return s.param("q", Db.like(q)).param("status", blank(status)).param("category", category).param("from", from).param("to", to);
    }

    static Row row(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Row(Db.uuid(rs, "id"), Db.uuid(rs, "category_id"), rs.getString("category_name"), Db.date(rs, "expense_date"), rs.getBigDecimal("amount"),
                rs.getString("currency"), rs.getBigDecimal("exchange_rate_to_pkr"), rs.getBigDecimal("amount_pkr"), rs.getString("payment_method"),
                rs.getString("vendor"), rs.getString("description"), Db.uuid(rs, "receipt_file_id"), rs.getString("status"), Db.uuid(rs, "created_by"),
                rs.getString("created_by_name"), rs.getString("approved_by_name"), Db.instant(rs, "approved_at"), rs.getString("rejection_reason"),
                Db.instant(rs, "created_at"), rs.getInt("version"));
    }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s.trim(); }
}
