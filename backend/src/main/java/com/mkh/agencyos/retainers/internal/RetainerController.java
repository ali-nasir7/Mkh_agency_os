package com.mkh.agencyos.retainers.internal;

import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.persistence.Db;
import com.mkh.agencyos.common.security.Perm;
import com.mkh.agencyos.common.web.PageResponse;
import com.mkh.agencyos.common.web.Paging;
import com.mkh.agencyos.retainers.RetainersApi;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Retainers (MP §6.H). Read with FINANCE_VIEW; every change is Founder-only (RETAINER_MANAGE). */
@RestController
@RequestMapping("/api/v1/retainers")
class RetainerController {

    record Row(UUID id, String code, UUID clientId, String clientName, String title, String currency, BigDecimal monthlyAmount, BigDecimal taxRate,
               int billingDay, LocalDate startDate, LocalDate nextBillingDate, LocalDate renewalDate, String status, BigDecimal monthlyPkrEstimate,
               Instant createdAt, int version) { }
    record InvoiceRef(UUID id, String number, String status, LocalDate periodStart, LocalDate periodEnd, BigDecimal total, BigDecimal balanceDue) { }
    record Detail(Row retainer, UUID serviceId, String serviceName, UUID sourceQuotationId, String sourceQuotationNumber, String cancelReason,
                  List<InvoiceRef> invoices) { }
    record CreateRequest(@NotNull UUID clientId, UUID serviceId, @NotBlank @Size(max = 200) String title, @NotNull @Pattern(regexp = "PKR|USD|CAD|AED") String currency,
                         @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal monthlyAmount, @DecimalMin("0") @DecimalMax("100") BigDecimal taxRate,
                         @Min(1) @Max(28) int billingDay, LocalDate startDate, LocalDate renewalDate) { }
    record UpdateRequest(@NotBlank @Size(max = 200) String title, @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal monthlyAmount,
                         @DecimalMin("0") @DecimalMax("100") BigDecimal taxRate, @Min(1) @Max(28) int billingDay, LocalDate renewalDate, int version) { }
    record ReasonRequest(@NotBlank @Size(max = 300) String reason) { }
    record RenewRequest(@NotNull LocalDate renewalDate) { }
    record IdResponse(UUID id) { }

    private static final Map<String, String> SORTS = Map.of("client", "c.name", "next", "r.next_billing_date", "amount", "r.monthly_amount",
            "renewal", "r.renewal_date", "code", "r.retainer_code");
    /** PKR estimate uses the most recent payment rate for the currency; display only, never stored (C-06). */
    private static final String SELECT = """
            SELECT r.*, c.name AS client_name,
              round(r.monthly_amount * CASE WHEN r.currency = 'PKR' THEN 1 ELSE
                (SELECT p.exchange_rate_to_pkr FROM payment p WHERE p.currency = r.currency AND p.voided_at IS NULL ORDER BY p.payment_date DESC LIMIT 1) END, 2) AS pkr
            FROM retainer r JOIN client c ON c.id = r.client_id""";
    private static final String WHERE = "\n" + """
             WHERE (CAST(:q AS text) IS NULL OR r.title ILIKE :q OR c.name ILIKE :q OR r.retainer_code ILIKE :q)
               AND (CAST(:status AS text) IS NULL OR r.status = :status)
               AND (CAST(:client AS uuid) IS NULL OR r.client_id = :client)""";

    private final JdbcClient jdbc;
    private final RetainerService retainers;

    RetainerController(JdbcClient jdbc, RetainerService retainers) { this.jdbc = jdbc; this.retainers = retainers; }

    @GetMapping
    @PreAuthorize(Perm.HAS + Perm.FINANCE_VIEW + Perm.END)
    @Transactional(readOnly = true)
    PageResponse<Row> list(@RequestParam(required = false) String q, @RequestParam(required = false) String status, @RequestParam(required = false) UUID clientId,
                           @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size, @RequestParam(required = false) String sort) {
        int[] w = Paging.window(page, size);
        List<Row> rows = jdbc.sql(SELECT + WHERE + " ORDER BY " + Paging.sqlOrder(sort, SORTS, "r.created_at DESC") + " LIMIT :l OFFSET :o")
                .param("q", Db.like(q)).param("status", status).param("client", clientId).param("l", w[1]).param("o", w[2])
                .query(RetainerController::row).list();
        long total = jdbc.sql("SELECT count(*) FROM retainer r JOIN client c ON c.id = r.client_id" + WHERE)
                .param("q", Db.like(q)).param("status", status).param("client", clientId).query(Long.class).single();
        return new PageResponse<>(rows, w[0], w[1], total, (int) Math.ceil(total / (double) w[1]));
    }

    @GetMapping("/{id}")
    @PreAuthorize(Perm.HAS + Perm.FINANCE_VIEW + Perm.END)
    @Transactional(readOnly = true)
    Detail detail(@PathVariable UUID id) {
        return jdbc.sql(SELECT.replace("FROM retainer r", ", s.name AS service_name, q.number AS quotation_number FROM retainer r")
                        + " LEFT JOIN service s ON s.id = r.service_id LEFT JOIN quotation q ON q.id = r.source_quotation_id WHERE r.id = :id")
                .param("id", id).query((rs, n) -> new Detail(row(rs, n), Db.uuid(rs, "service_id"), rs.getString("service_name"),
                        Db.uuid(rs, "source_quotation_id"), rs.getString("quotation_number"), rs.getString("cancel_reason"), invoices(id)))
                .optional().orElseThrow(() -> ApiException.notFound("Retainer"));
    }

    @PostMapping
    @PreAuthorize(Perm.HAS + Perm.RETAINER_MANAGE + Perm.END)
    @ResponseStatus(HttpStatus.CREATED)
    IdResponse create(@Valid @RequestBody CreateRequest b) {
        return new IdResponse(retainers.create(new RetainersApi.NewRetainer(b.clientId(), b.serviceId(), null, null, null, b.title(), b.currency(),
                b.monthlyAmount(), b.taxRate(), b.billingDay(), b.startDate(), b.renewalDate())));
    }

    @PutMapping("/{id}")
    @PreAuthorize(Perm.HAS + Perm.RETAINER_MANAGE + Perm.END)
    void update(@PathVariable UUID id, @Valid @RequestBody UpdateRequest b) {
        retainers.update(id, b.version(), b.title(), b.monthlyAmount(), b.taxRate(), b.billingDay(), b.renewalDate());
    }

    @PostMapping("/{id}/pause")
    @PreAuthorize(Perm.HAS + Perm.RETAINER_MANAGE + Perm.END)
    void pause(@PathVariable UUID id) { retainers.pause(id); }

    @PostMapping("/{id}/resume")
    @PreAuthorize(Perm.HAS + Perm.RETAINER_MANAGE + Perm.END)
    void resume(@PathVariable UUID id) { retainers.resume(id); }

    @PostMapping("/{id}/cancel")
    @PreAuthorize(Perm.HAS + Perm.RETAINER_MANAGE + Perm.END)
    void cancel(@PathVariable UUID id, @Valid @RequestBody ReasonRequest b) { retainers.cancel(id, b.reason()); }

    @PostMapping("/{id}/renew")
    @PreAuthorize(Perm.HAS + Perm.RETAINER_MANAGE + Perm.END)
    void renew(@PathVariable UUID id, @Valid @RequestBody RenewRequest b) { retainers.renew(id, b.renewalDate()); }

    /** Creates the next draft now if it is inside the lead window (same rule as the daily job). */
    @PostMapping("/{id}/generate-draft")
    @PreAuthorize(Perm.HAS + Perm.RETAINER_MANAGE + Perm.END)
    IdResponse generate(@PathVariable UUID id) {
        UUID inv = retainers.generateDraftIfDue(id);
        if (inv == null) throw ApiException.invalid("NOT_DUE", "No draft is due yet for this retainer, or one already exists for the next period.");
        return new IdResponse(inv);
    }

    private List<InvoiceRef> invoices(UUID id) {
        return jdbc.sql("SELECT id, number, status, period_start, period_end, total, balance_due FROM invoice WHERE retainer_id = :id ORDER BY period_start DESC")
                .param("id", id).query((rs, n) -> new InvoiceRef(Db.uuid(rs, "id"), rs.getString("number"), rs.getString("status"),
                        Db.date(rs, "period_start"), Db.date(rs, "period_end"), rs.getBigDecimal("total"), rs.getBigDecimal("balance_due"))).list();
    }

    static Row row(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Row(Db.uuid(rs, "id"), rs.getString("retainer_code"), Db.uuid(rs, "client_id"), rs.getString("client_name"), rs.getString("title"),
                rs.getString("currency"), rs.getBigDecimal("monthly_amount"), rs.getBigDecimal("tax_rate"), rs.getInt("billing_day"), Db.date(rs, "start_date"),
                Db.date(rs, "next_billing_date"), Db.date(rs, "renewal_date"), rs.getString("status"), rs.getBigDecimal("pkr"), Db.instant(rs, "created_at"),
                rs.getInt("version"));
    }
}
