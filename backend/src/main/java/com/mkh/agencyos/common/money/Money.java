package com.mkh.agencyos.common.money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * An amount in one currency, always held at 2 decimal places (A-03).
 * Arithmetic between different currencies is refused.
 */
public record Money(BigDecimal amount, CurrencyCode currency) implements Comparable<Money> {

    public static final int SCALE = 2;
    public static final RoundingMode ROUNDING = RoundingMode.HALF_UP;

    public Money {
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(currency, "currency");
        amount = amount.setScale(SCALE, ROUNDING);
    }

    public static Money of(String amount, CurrencyCode currency) {
        return new Money(new BigDecimal(amount), currency);
    }

    public static Money of(BigDecimal amount, CurrencyCode currency) {
        return new Money(amount, currency);
    }

    public static Money zero(CurrencyCode currency) {
        return new Money(BigDecimal.ZERO, currency);
    }

    public Money plus(Money other) {
        requireSameCurrency(other);
        return new Money(amount.add(other.amount), currency);
    }

    public Money minus(Money other) {
        requireSameCurrency(other);
        return new Money(amount.subtract(other.amount), currency);
    }

    public Money times(BigDecimal factor) {
        return new Money(amount.multiply(factor), currency);
    }

    /** Percentage of this amount, e.g. 15 → 15 %. */
    public Money percent(BigDecimal rate) {
        return new Money(amount.multiply(rate).divide(BigDecimal.valueOf(100), SCALE + 6, ROUNDING), currency);
    }

    /** Converts to the base currency with a rate expressed as base units per one unit of this currency. */
    public Money toBase(BigDecimal rateToBase) {
        if (currency == CurrencyCode.BASE) {
            if (rateToBase.compareTo(BigDecimal.ONE) != 0) {
                throw new IllegalArgumentException("A PKR amount must use rate 1");
            }
            return this;
        }
        if (rateToBase.signum() <= 0) {
            throw new IllegalArgumentException("Exchange rate must be positive");
        }
        return new Money(amount.multiply(rateToBase), CurrencyCode.BASE);
    }

    public boolean isZero() {
        return amount.signum() == 0;
    }

    public boolean isNegative() {
        return amount.signum() < 0;
    }

    public boolean isPositive() {
        return amount.signum() > 0;
    }

    @Override
    public int compareTo(Money other) {
        requireSameCurrency(other);
        return amount.compareTo(other.amount);
    }

    private void requireSameCurrency(Money other) {
        if (other.currency != currency) {
            throw new IllegalArgumentException("Currency mismatch: " + currency + " vs " + other.currency);
        }
    }

    @Override
    public String toString() {
        return currency + " " + amount.toPlainString();
    }
}
