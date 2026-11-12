package com.mkh.agencyos.billing.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.mkh.agencyos.common.money.CurrencyCode;
import com.mkh.agencyos.common.money.Money;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class InvoiceStatusPolicyTest {

    private static final LocalDate DUE = LocalDate.of(2026, 11, 14);
    private static Money usd(String v) { return Money.of(v, CurrencyCode.USD); }

    private static InvoiceStatus derive(String paid, String credited, LocalDate today) {
        return InvoiceStatusPolicy.derive(InvoiceStatus.ISSUED, usd("1000"), usd(paid), usd(credited), DUE, today);
    }

    @Test
    void lifecycle() {
        assertEquals(InvoiceStatus.ISSUED, derive("0", "0", DUE));
        assertEquals(InvoiceStatus.PARTIALLY_PAID, derive("400", "0", DUE));
        assertEquals(InvoiceStatus.PAID, derive("1000", "0", DUE.plusDays(30)));
        assertEquals(InvoiceStatus.PAID, derive("600", "400", DUE));
        assertEquals(InvoiceStatus.OVERDUE, derive("0", "0", DUE.plusDays(1)));
        assertEquals(InvoiceStatus.OVERDUE, derive("400", "0", DUE.plusDays(1)));
        assertEquals(InvoiceStatus.ISSUED, derive("0", "200", DUE), "a credit note alone is not a payment");
        assertEquals(InvoiceStatus.PAID, derive("0", "1000", DUE), "fully credited");
    }

    @Test
    void draftsAndCancelledInvoicesKeepTheirStatus() {
        assertEquals(InvoiceStatus.DRAFT, InvoiceStatusPolicy.derive(InvoiceStatus.DRAFT, usd("10"), usd("0"), usd("0"), DUE, DUE));
        assertEquals(InvoiceStatus.CANCELLED, InvoiceStatusPolicy.derive(InvoiceStatus.CANCELLED, usd("10"), usd("0"), usd("0"), DUE, DUE));
    }

    @Test
    void refusesOverpaymentWrongCurrencyAndPaymentsOnDrafts() {
        assertThrows(IllegalArgumentException.class, () -> InvoiceStatusPolicy.checkPayment(InvoiceStatus.ISSUED, usd("100"), usd("100.01")));
        assertThrows(IllegalArgumentException.class, () -> InvoiceStatusPolicy.checkPayment(InvoiceStatus.ISSUED, usd("100"), Money.of("10", CurrencyCode.PKR)));
        assertThrows(IllegalStateException.class, () -> InvoiceStatusPolicy.checkPayment(InvoiceStatus.DRAFT, usd("100"), usd("10")));
        assertThrows(IllegalStateException.class, () -> InvoiceStatusPolicy.checkPayment(InvoiceStatus.PAID, usd("0"), usd("10")));
        InvoiceStatusPolicy.checkPayment(InvoiceStatus.OVERDUE, usd("100"), usd("100"));
    }

    @Test
    void cancellingAPaidInvoiceRequiresACreditNote() {
        assertThrows(IllegalStateException.class, () -> InvoiceStatusPolicy.checkCancel(InvoiceStatus.PARTIALLY_PAID, usd("1"), usd("0")));
        InvoiceStatusPolicy.checkCancel(InvoiceStatus.OVERDUE, usd("0"), usd("0"));
    }

    @Test
    void neverAcceptsMoreThanTheTotal() {
        assertThrows(IllegalStateException.class, () -> derive("900", "200", DUE));
    }
}
