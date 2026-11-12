package com.mkh.agencyos.finance.internal;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.security.Perm;
import com.mkh.agencyos.common.time.BusinessClock;
import com.mkh.agencyos.common.web.Csv;
import com.mkh.agencyos.finance.FinanceReports;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Financial reports (FIN-04). Defaults to the current month in Karachi when no range is given. */
@RestController
@RequestMapping("/api/v1/reports/finance")
@PreAuthorize(Perm.HAS + Perm.FINANCE_REPORT_VIEW + Perm.END)
class ReportController {

    private final FinanceReports reports;
    private final BusinessClock clock;
    private final AuditTrail audit;

    ReportController(FinanceReports reports, BusinessClock clock, AuditTrail audit) { this.reports = reports; this.clock = clock; this.audit = audit; }

    @GetMapping("/summary")
    FinanceReports.Summary summary(@RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to) {
        LocalDate[] r = range(from, to);
        return reports.summary(r[0], r[1]);
    }

    @GetMapping("/monthly")
    List<FinanceReports.Month> monthly(@RequestParam(defaultValue = "12") int months, @RequestParam(required = false) LocalDate end) {
        return reports.monthly(end == null ? clock.today() : end, months);
    }

    @GetMapping("/by-service")
    List<FinanceReports.Breakdown> byService(@RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to) {
        LocalDate[] r = range(from, to);
        return reports.byService(r[0], r[1]);
    }

    @GetMapping("/by-client")
    List<FinanceReports.Breakdown> byClient(@RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to,
                                            @RequestParam(defaultValue = "50") int limit) {
        LocalDate[] r = range(from, to);
        return reports.byClient(r[0], r[1], limit);
    }

    @GetMapping("/expenses-by-category")
    List<FinanceReports.CategoryTotal> expenses(@RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to) {
        LocalDate[] r = range(from, to);
        return reports.expensesByCategory(r[0], r[1]);
    }

    @GetMapping("/outstanding-by-currency")
    List<FinanceReports.CurrencyOutstanding> outstanding() { return reports.outstandingByCurrency(); }

    /** CSV of one report: monthly, by-service, by-client or expenses-by-category. */
    @GetMapping("/export")
    ResponseEntity<byte[]> export(@RequestParam String report, @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to) {
        LocalDate[] r = range(from, to);
        audit.record("REPORT_EXPORTED", "report", null, null, Map.of("report", report, "from", r[0].toString(), "to", r[1].toString()));
        String suffix = "-" + r[0] + "_" + r[1] + ".csv";
        return switch (report) {
            case "monthly" -> Csv.download("finance-monthly.csv", List.of("Month", "Invoiced PKR", "Collected PKR", "Expenses PKR"),
                    reports.monthly(r[1], 12).stream().map(m -> List.<Object>of(m.month(), m.invoicedPkr(), m.collectedPkr(), m.expensesPkr())).toList());
            case "by-service" -> Csv.download("revenue-by-service" + suffix, List.of("Service", "Invoiced PKR", "Collected PKR", "Outstanding PKR"),
                    reports.byService(r[0], r[1]).stream().map(b -> List.<Object>of(b.name(), b.invoicedPkr(), b.collectedPkr(), b.outstandingPkr())).toList());
            case "by-client" -> Csv.download("revenue-by-client" + suffix, List.of("Client", "Invoiced PKR", "Collected PKR", "Outstanding PKR"),
                    reports.byClient(r[0], r[1], 500).stream().map(b -> List.<Object>of(b.name(), b.invoicedPkr(), b.collectedPkr(), b.outstandingPkr())).toList());
            case "expenses-by-category" -> Csv.download("expenses-by-category" + suffix, List.of("Category", "Amount PKR", "Count"),
                    reports.expensesByCategory(r[0], r[1]).stream().map(c -> List.<Object>of(c.name(), c.amountPkr(), c.count())).toList());
            default -> throw ApiException.field("report", "Unknown report.");
        };
    }

    private LocalDate[] range(LocalDate from, LocalDate to) {
        LocalDate today = clock.today();
        LocalDate f = from == null ? today.withDayOfMonth(1) : from;
        LocalDate t = to == null ? (from == null ? today : f.plusMonths(1).minusDays(1)) : to;
        return new LocalDate[] { f, t };
    }
}
