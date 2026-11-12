package com.mkh.agencyos.finance.internal;
public final class WiredFinance {
    public static com.mkh.agencyos.finance.FinanceReports create(org.springframework.jdbc.core.simple.JdbcClient jdbc) { return new FinanceReportService(jdbc); }
}
