package com.mkh.agencyos.documents;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.mkh.agencyos.common.money.CurrencyCode;
import com.mkh.agencyos.common.money.Money;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class TextFormatsTest {

    @Test
    void referencePayslipWording() {
        assertEquals("Rupees Seventy-Eight Thousand Six Hundred Thirty Only", AmountInWords.rupees(new BigDecimal("78630")));
    }

    @Test
    void amountInWordsEdgeCases() {
        assertEquals("Rupees Zero Only", AmountInWords.rupees(BigDecimal.ZERO));
        assertEquals("Rupees One Million Two Hundred Thousand Five Only", AmountInWords.rupees(new BigDecimal("1200005")));
        assertEquals("Rupees Ninety-Nine and Fifty Paisa Only", AmountInWords.rupees(new BigDecimal("99.50")));
        assertEquals("Rupees One Hundred Eleven Only", AmountInWords.rupees(new BigDecimal("111")));
    }

    @Test
    void moneyAndDatesAsOnTheReferenceInvoice() {
        assertEquals("PKR 65,000", MoneyText.format(Money.of("65000", CurrencyCode.PKR)));
        assertEquals("USD 1,450.50", MoneyText.format(Money.of("1450.5", CurrencyCode.USD)));
        assertEquals("50,000", MoneyText.amount(new BigDecimal("50000.00")));
        assertEquals("19-10-2026", MoneyText.date(LocalDate.of(2026, 10, 19)));
    }
}
