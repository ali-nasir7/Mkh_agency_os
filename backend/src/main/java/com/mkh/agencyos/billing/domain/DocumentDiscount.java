package com.mkh.agencyos.billing.domain;

import java.math.BigDecimal;
import java.util.Objects;

/** Whole-document discount (A-13): a fixed amount or a percentage of the lines' subtotal. */
public record DocumentDiscount(Type type, BigDecimal value) {

    public enum Type { AMOUNT, PERCENT }

    public static final DocumentDiscount NONE = new DocumentDiscount(Type.AMOUNT, BigDecimal.ZERO);

    public DocumentDiscount {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(value, "value");
        if (value.signum() < 0) throw new IllegalArgumentException("Discount cannot be negative");
        if (type == Type.PERCENT && value.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new IllegalArgumentException("Discount percent cannot exceed 100");
        }
    }
}
