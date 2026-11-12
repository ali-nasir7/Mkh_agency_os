package com.mkh.agencyos.common.money;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void roundsHalfUpToTwoDecimals() {
        assertEquals(new BigDecimal("10.13"), Money.of("10.125", CurrencyCode.PKR).amount());
        assertEquals(new BigDecimal("10.12"), Money.of("10.1249", CurrencyCode.PKR).amount());
    }

    @Test
    void refusesMixedCurrencies() {
        assertThrows(IllegalArgumentException.class, () -> Money.of("1", CurrencyCode.USD).plus(Money.of("1", CurrencyCode.PKR)));
    }

    @Test
    void convertsToPkrWithTheRecordedRate() {
        assertEquals(Money.of("280500.00", CurrencyCode.PKR), Money.of("1000", CurrencyCode.USD).toBase(new BigDecimal("280.50")));
        assertEquals(Money.of("123.45", CurrencyCode.PKR), Money.of("123.45", CurrencyCode.PKR).toBase(BigDecimal.ONE));
        assertThrows(IllegalArgumentException.class, () -> Money.of("1", CurrencyCode.PKR).toBase(new BigDecimal("2")));
        assertThrows(IllegalArgumentException.class, () -> Money.of("1", CurrencyCode.AED).toBase(BigDecimal.ZERO));
    }

    @Test
    void percentage() {
        assertEquals(Money.of("6.50", CurrencyCode.CAD), Money.of("65", CurrencyCode.CAD).percent(BigDecimal.TEN));
        assertEquals(Money.of("0.01", CurrencyCode.CAD), Money.of("0.05", CurrencyCode.CAD).percent(new BigDecimal("15")));
    }
}
