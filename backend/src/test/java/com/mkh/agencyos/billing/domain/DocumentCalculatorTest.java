package com.mkh.agencyos.billing.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.mkh.agencyos.common.money.CurrencyCode;
import com.mkh.agencyos.common.money.Money;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class DocumentCalculatorTest {

    private static DocumentLine line(String qty, String price, String discount, String tax) {
        return new DocumentLine(new BigDecimal(qty), new BigDecimal(price), new BigDecimal(discount), new BigDecimal(tax));
    }

    private static Money pkr(String v) { return Money.of(v, CurrencyCode.PKR); }

    @Test
    void referenceInvoiceTotalWithZeroTax() {
        DocumentTotals t = DocumentCalculator.calculate(CurrencyCode.PKR, List.of(
                line("1", "40000", "0", "0"), line("1", "10000", "0", "0"), line("1", "5000", "0", "0"),
                line("1", "5000", "0", "0"), line("1", "5000", "0", "0")), DocumentDiscount.NONE);
        assertEquals(pkr("65000"), t.total());
        assertEquals(pkr("0"), t.taxTotal());
    }

    @Test
    void taxIsPerLineOnTheDiscountedAmount() {
        DocumentTotals t = DocumentCalculator.calculate(CurrencyCode.PKR, List.of(
                line("3", "333.33", "0", "15"),  // gross 999.99, tax 150.00 (149.9985)
                line("1", "100", "10", "0")),    // 90
                DocumentDiscount.NONE);
        assertEquals(pkr("1099.99"), t.subtotal());
        assertEquals(pkr("10.00"), t.discountTotal());
        assertEquals(pkr("150.00"), t.taxTotal());
        assertEquals(pkr("1239.99"), t.total());
        assertEquals(pkr("1149.99"), t.lines().get(0).lineTotal());
    }

    @Test
    void documentDiscountIsSharedExactlyAcrossLines() {
        DocumentTotals t = DocumentCalculator.calculate(CurrencyCode.USD, List.of(
                line("1", "100", "0", "0"), line("1", "100", "0", "0"), line("1", "100", "0", "0")),
                new DocumentDiscount(DocumentDiscount.Type.AMOUNT, new BigDecimal("100")));
        BigDecimal shares = t.lines().stream().map(l -> l.discount().amount()).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(new BigDecimal("100.00"), shares);
        assertEquals(Money.of("200", CurrencyCode.USD), t.total());
        assertEquals(new BigDecimal("33.34"), t.lines().get(0).discount().amount());
    }

    @Test
    void percentDiscountReducesTaxBase() {
        DocumentTotals t = DocumentCalculator.calculate(CurrencyCode.AED, List.of(line("2", "500", "0", "5")),
                new DocumentDiscount(DocumentDiscount.Type.PERCENT, BigDecimal.TEN));
        assertEquals(Money.of("100", CurrencyCode.AED), t.discountTotal());
        assertEquals(Money.of("45", CurrencyCode.AED), t.taxTotal());
        assertEquals(Money.of("945", CurrencyCode.AED), t.total());
    }

    @Test
    void refusesInvalidInput() {
        assertThrows(IllegalArgumentException.class, () -> line("0", "1", "0", "0"));
        assertThrows(IllegalArgumentException.class, () -> line("1", "-1", "0", "0"));
        assertThrows(IllegalArgumentException.class, () -> line("1", "1", "0", "101"));
        assertThrows(IllegalArgumentException.class, () -> DocumentCalculator.calculate(CurrencyCode.PKR, List.of(line("1", "10", "11", "0")), null));
        assertThrows(IllegalArgumentException.class, () -> DocumentCalculator.calculate(CurrencyCode.PKR, List.of(line("1", "10", "0", "0")),
                new DocumentDiscount(DocumentDiscount.Type.AMOUNT, new BigDecimal("10.01"))));
    }

    @Test
    void emptyDocumentIsZero() {
        DocumentTotals t = DocumentCalculator.calculate(CurrencyCode.PKR, List.of(), null);
        assertEquals(pkr("0"), t.total());
    }
}
