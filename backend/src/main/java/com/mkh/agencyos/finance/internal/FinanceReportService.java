package com.mkh.agencyos.finance.internal;

import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.persistence.Db;
import com.mkh.agencyos.finance.FinanceReports;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** SQL for docs/02 §3. Every amount is rounded per document before summing, like the invoices themselves. */
@Service
@Transactional(readOnly = true)
class FinanceReportService implements FinanceReports {

    /** PKR value of an invoice amount at its issue-date rate. */
    static final String RATE = "COALESCE(i.exchange_rate_to_pkr_at_issue, 1)";

    static final String INVOICED = """
            SELECT COALESCE(sum(round(i.total * COALESCE(i.exchange_rate_to_pkr_at_issue, 1), 2)), 0) FROM invoice i
            WHERE i.status NOT IN ('DRAFT','CANCELLED') AND i.issue_date BETWEEN :from AND :to""";
    static final String CREDIT_NOTES = """
            SELECT COALESCE(sum(round(cn.amount * cn.exchange_rate_to_pkr, 2)), 0) FROM credit_note cn
            WHERE (cn.issued_at AT TIME ZONE 'Asia/Karachi')::date BETWEEN :from AND :to""";
    static final String COLLECTED = """
            SELECT COALESCE(sum(p.amount_pkr), 0) FROM payment p WHERE p.voided_at IS NULL AND p.payment_date BETWEEN :from AND :to""";
    static final String EXPENSES = """
            SELECT COALESCE(sum(e.amount_pkr), 0) FROM expense e WHERE e.status = 'APPROVED' AND e.expense_date BETWEEN :from AND :to""";
    static final String OUTSTANDING = """
            SELECT COALESCE(sum(round(i.balance_due * COALESCE(i.exchange_rate_to_pkr_at_issue, 1), 2)), 0) AS amount,
                   COALESCE(sum(round(i.balance_due * COALESCE(i.exchange_rate_to_pkr_at_issue, 1), 2)) FILTER (WHERE i.status = 'OVERDUE'), 0) AS overdue,
                   count(*) FILTER (WHERE i.status = 'OVERDUE') AS overdue_count
            FROM invoice i WHERE i.status IN ('ISSUED','PARTIALLY_PAID','OVERDUE')""";
    /** Estimate: ACTIVE retainers at the latest recorded payment rate for their currency (docs/02 §3). Currencies with no rate yet are excluded. */
    static final String RUN_RATE = """
            SELECT COALESCE(sum(round(r.monthly_amount * (1 + r.tax_rate / 100) * CASE WHEN r.currency = 'PKR' THEN 1 ELSE
              (SELECT p.exchange_rate_to_pkr FROM payment p WHERE p.currency = r.currency AND p.voided_at IS NULL ORDER BY p.payment_date DESC, p.recorded_at DESC LIMIT 1) END, 2)), 0)
            FROM retainer r WHERE r.status = 'ACTIVE'""";
    /** Fully paid foreign invoices whose last payment falls in the period: collected PKR minus (total − credits) at the issue rate. */
    static final String FX_DIFFERENCE = """
            SELECT COALESCE(sum(x.collected - round((x.total - x.credited) * x.rate, 2)), 0) FROM (
              SELECT i.id, i.total, i.amount_credited AS credited, i.exchange_rate_to_pkr_at_issue AS rate,
                     sum(p.amount_pkr) AS collected, max(p.payment_date) AS last_paid
              FROM invoice i JOIN payment p ON p.invoice_id = i.id AND p.voided_at IS NULL
              WHERE i.status = 'PAID' AND i.currency <> 'PKR'
              GROUP BY i.id) x
            WHERE x.last_paid BETWEEN :from AND :to""";
    static final String BY_TYPE = """
            SELECT t.invoice_type,
              (SELECT COALESCE(sum(round(i.total * COALESCE(i.exchange_rate_to_pkr_at_issue, 1), 2)), 0) FROM invoice i
                 WHERE i.invoice_type = t.invoice_type AND i.status NOT IN ('DRAFT','CANCELLED') AND i.issue_date BETWEEN :from AND :to) AS invoiced,
              (SELECT COALESCE(sum(p.amount_pkr), 0) FROM payment p JOIN invoice i ON i.id = p.invoice_id
                 WHERE i.invoice_type = t.invoice_type AND p.voided_at IS NULL AND p.payment_date BETWEEN :from AND :to) AS collected
            FROM (VALUES ('ONE_TIME'), ('RETAINER'), ('MANUAL')) AS t(invoice_type)""";
    static final String MONTHLY = """
            SELECT to_char(m, 'YYYY-MM') AS month,
              (SELECT COALESCE(sum(round(i.total * COALESCE(i.exchange_rate_to_pkr_at_issue, 1), 2)), 0) FROM invoice i
                 WHERE i.status NOT IN ('DRAFT','CANCELLED') AND date_trunc('month', i.issue_date) = m)
              - (SELECT COALESCE(sum(round(cn.amount * cn.exchange_rate_to_pkr, 2)), 0) FROM credit_note cn
                 WHERE date_trunc('month', (cn.issued_at AT TIME ZONE 'Asia/Karachi')::date) = m) AS invoiced,
              (SELECT COALESCE(sum(p.amount_pkr), 0) FROM payment p WHERE p.voided_at IS NULL AND date_trunc('month', p.payment_date) = m) AS collected,
              (SELECT COALESCE(sum(e.amount_pkr), 0) FROM expense e WHERE e.status = 'APPROVED' AND date_trunc('month', e.expense_date) = m) AS expenses
            FROM generate_series(date_trunc('month', CAST(:start AS date)), date_trunc('month', CAST(:end AS date)), interval '1 month') AS m
            ORDER BY m""";
    /**
     * Each issued invoice's PKR total is spread over its lines by line_total share (so document discounts
     * are spread too); payments are spread with the same shares. Lines without a service count as "Other".
     */
    static final String LINE_SHARES = """
            WITH share AS (
              SELECT i.id AS invoice_id, ii.service_id, i.issue_date, i.client_id,
                     CASE WHEN sum(ii.line_total) OVER (PARTITION BY i.id) = 0 THEN 0
                          ELSE ii.line_total / sum(ii.line_total) OVER (PARTITION BY i.id) END AS w,
                     i.total * COALESCE(i.exchange_rate_to_pkr_at_issue, 1) AS total_pkr,
                     i.balance_due * COALESCE(i.exchange_rate_to_pkr_at_issue, 1) AS balance_pkr, i.status
              FROM invoice i JOIN invoice_item ii ON ii.invoice_id = i.id
              WHERE i.status NOT IN ('DRAFT','CANCELLED'))
            """;
    static final String BY_SERVICE = LINE_SHARES + """
            , paid AS (
              SELECT p.invoice_id, sum(p.amount_pkr) AS amt FROM payment p
              WHERE p.voided_at IS NULL AND p.payment_date BETWEEN :from AND :to GROUP BY p.invoice_id)
            SELECT * FROM (
              SELECT s.service_id AS id, COALESCE(sv.name, 'Other') AS name,
                round(COALESCE(sum(s.w * s.total_pkr) FILTER (WHERE s.issue_date BETWEEN :from AND :to), 0), 2) AS invoiced,
                round(COALESCE(sum(s.w * pd.amt), 0), 2) AS collected,
                round(COALESCE(sum(s.w * s.balance_pkr) FILTER (WHERE s.status IN ('ISSUED','PARTIALLY_PAID','OVERDUE')), 0), 2) AS outstanding
              FROM share s LEFT JOIN paid pd ON pd.invoice_id = s.invoice_id LEFT JOIN service sv ON sv.id = s.service_id
              GROUP BY s.service_id, sv.name) x
            WHERE x.invoiced <> 0 OR x.collected <> 0 OR x.outstanding <> 0
            ORDER BY x.invoiced DESC, x.name""";
    static final String BY_CLIENT = """
            SELECT c.id, c.name,
              (SELECT COALESCE(sum(round(i.total * COALESCE(i.exchange_rate_to_pkr_at_issue, 1), 2)), 0) FROM invoice i
                 WHERE i.client_id = c.id AND i.status NOT IN ('DRAFT','CANCELLED') AND i.issue_date BETWEEN :from AND :to) AS invoiced,
              (SELECT COALESCE(sum(p.amount_pkr), 0) FROM payment p JOIN invoice i ON i.id = p.invoice_id
                 WHERE i.client_id = c.id AND p.voided_at IS NULL AND p.payment_date BETWEEN :from AND :to) AS collected,
              (SELECT COALESCE(sum(round(i.balance_due * COALESCE(i.exchange_rate_to_pkr_at_issue, 1), 2)), 0) FROM invoice i
                 WHERE i.client_id = c.id AND i.status IN ('ISSUED','PARTIALLY_PAID','OVERDUE')) AS outstanding
            FROM client c""";
    static final String EXPENSES_BY_CATEGORY = """
            SELECT ec.id, ec.name, COALESCE(sum(e.amount_pkr), 0) AS amount, count(e.id) AS n
            FROM expense_category ec JOIN expense e ON e.category_id = ec.id AND e.status = 'APPROVED' AND e.expense_date BETWEEN :from AND :to
            GROUP BY ec.id, ec.name ORDER BY amount DESC""";
    static final String OUTSTANDING_BY_CURRENCY = """
            SELECT i.currency, sum(i.balance_due) AS outstanding, sum(round(i.balance_due * COALESCE(i.exchange_rate_to_pkr_at_issue, 1), 2)) AS pkr, count(*) AS n
            FROM invoice i WHERE i.status IN ('ISSUED','PARTIALLY_PAID','OVERDUE') GROUP BY i.currency ORDER BY pkr DESC""";

    private final JdbcClient jdbc;

    FinanceReportService(JdbcClient jdbc) { this.jdbc = jdbc; }

    @Override
    public Summary summary(LocalDate from, LocalDate to) {
        check(from, to);
        BigDecimal invoiced = amount(INVOICED, from, to);
        BigDecimal credits = amount(CREDIT_NOTES, from, to);
        BigDecimal collected = amount(COLLECTED, from, to);
        BigDecimal expenses = amount(EXPENSES, from, to);
        record Out(BigDecimal amount, BigDecimal overdue, long overdueCount) { }
        Out out = jdbc.sql(OUTSTANDING).query((rs, n) -> new Out(rs.getBigDecimal("amount"), rs.getBigDecimal("overdue"), rs.getLong("overdue_count"))).single();
        BigDecimal runRate = jdbc.sql(RUN_RATE).query(BigDecimal.class).single();
        BigDecimal fx = amount(FX_DIFFERENCE, from, to);
        List<TypeSplit> types = jdbc.sql(BY_TYPE).param("from", from).param("to", to)
                .query((rs, n) -> new TypeSplit(rs.getString(1), rs.getBigDecimal(2), rs.getBigDecimal(3))).list();
        BigDecimal netInvoiced = invoiced.subtract(credits);
        return new Summary(from, to, invoiced, credits, netInvoiced, collected, expenses, collected.subtract(expenses), netInvoiced.subtract(expenses),
                out.amount(), out.overdue(), out.overdueCount(), runRate, fx, types);
    }

    @Override
    public List<Month> monthly(LocalDate endMonth, int months) {
        if (months < 1 || months > 36) throw ApiException.field("months", "Choose between 1 and 36 months.");
        LocalDate end = endMonth.withDayOfMonth(1);
        return jdbc.sql(MONTHLY).param("start", end.minusMonths(months - 1L)).param("end", end)
                .query((rs, n) -> new Month(rs.getString("month"), rs.getBigDecimal("invoiced"), rs.getBigDecimal("collected"), rs.getBigDecimal("expenses"))).list();
    }

    @Override
    public List<Breakdown> byService(LocalDate from, LocalDate to) {
        check(from, to);
        return jdbc.sql(BY_SERVICE).param("from", from).param("to", to).query(FinanceReportService::breakdown).list();
    }

    @Override
    public List<Breakdown> byClient(LocalDate from, LocalDate to, int limit) {
        check(from, to);
        return jdbc.sql("SELECT * FROM (" + BY_CLIENT + ") x WHERE x.invoiced <> 0 OR x.collected <> 0 OR x.outstanding <> 0 ORDER BY x.invoiced DESC, x.name LIMIT :limit")
                .param("from", from).param("to", to).param("limit", Math.clamp(limit, 1, 500)).query(FinanceReportService::breakdown).list();
    }

    @Override
    public List<CategoryTotal> expensesByCategory(LocalDate from, LocalDate to) {
        check(from, to);
        return jdbc.sql(EXPENSES_BY_CATEGORY).param("from", from).param("to", to)
                .query((rs, n) -> new CategoryTotal(Db.uuid(rs, "id"), rs.getString("name"), rs.getBigDecimal("amount"), rs.getLong("n"))).list();
    }

    @Override
    public List<CurrencyOutstanding> outstandingByCurrency() {
        return jdbc.sql(OUTSTANDING_BY_CURRENCY)
                .query((rs, n) -> new CurrencyOutstanding(rs.getString("currency"), rs.getBigDecimal("outstanding"), rs.getBigDecimal("pkr"), rs.getLong("n"))).list();
    }

    private BigDecimal amount(String sql, LocalDate from, LocalDate to) {
        return jdbc.sql(sql).param("from", from).param("to", to).query(BigDecimal.class).single();
    }

    private static void check(LocalDate from, LocalDate to) {
        if (from == null || to == null) throw ApiException.field("from", "Choose a date range.");
        if (to.isBefore(from)) throw ApiException.field("to", "The end date is before the start date.");
        if (from.plusYears(5).isBefore(to)) throw ApiException.field("to", "Choose a range of at most 5 years.");
    }

    private static Breakdown breakdown(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Breakdown(Db.uuid(rs, "id"), rs.getString("name"), rs.getBigDecimal("invoiced"), rs.getBigDecimal("collected"), rs.getBigDecimal("outstanding"));
    }
}
