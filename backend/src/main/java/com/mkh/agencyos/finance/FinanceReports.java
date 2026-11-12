package com.mkh.agencyos.finance;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Financial figures in PKR, defined exactly as in docs/02 §3. Invoiced, collected, outstanding and
 * expenses are always separate numbers (FIN-05); nothing counts as collected without a payment (FIN-06).
 */
public interface FinanceReports {

    record TypeSplit(String invoiceType, BigDecimal invoicedPkr, BigDecimal collectedPkr) { }

    record Summary(LocalDate from, LocalDate to, BigDecimal invoicedPkr, BigDecimal creditNotesPkr, BigDecimal netInvoicedPkr, BigDecimal collectedPkr,
                   BigDecimal expensesPkr, BigDecimal netCashPkr, BigDecimal netAccrualPkr, BigDecimal outstandingPkr, BigDecimal overduePkr,
                   long overdueCount, BigDecimal retainerRunRatePkr, BigDecimal exchangeDifferencePkr, List<TypeSplit> byType) { }

    record Month(String month, BigDecimal invoicedPkr, BigDecimal collectedPkr, BigDecimal expensesPkr) { }

    record Breakdown(UUID id, String name, BigDecimal invoicedPkr, BigDecimal collectedPkr, BigDecimal outstandingPkr) { }

    record CategoryTotal(UUID id, String name, BigDecimal amountPkr, long count) { }

    record CurrencyOutstanding(String currency, BigDecimal outstanding, BigDecimal outstandingPkr, long invoices) { }

    Summary summary(LocalDate from, LocalDate to);

    /** Last {@code months} calendar months ending with the month of {@code endMonth}, oldest first. */
    List<Month> monthly(LocalDate endMonth, int months);

    List<Breakdown> byService(LocalDate from, LocalDate to);

    List<Breakdown> byClient(LocalDate from, LocalDate to, int limit);

    List<CategoryTotal> expensesByCategory(LocalDate from, LocalDate to);

    List<CurrencyOutstanding> outstandingByCurrency();
}
