package com.mkh.agencyos.billing.domain;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Input for one quotation or invoice line. Amounts are in the document currency.
 *
 * @param quantity        greater than zero
 * @param unitPrice       zero or more
 * @param discountAmount  line discount, zero or more, never above quantity × unit price
 * @param taxRate         percent, 0 to 100 (C-07: never assumed; callers resolve it explicitly)
 */
public record DocumentLine(BigDecimal quantity, BigDecimal unitPrice, BigDecimal discountAmount, BigDecimal taxRate) {

    public DocumentLine {
        Objects.requireNonNull(quantity, "quantity");
        Objects.requireNonNull(unitPrice, "unitPrice");
        discountAmount = discountAmount == null ? BigDecimal.ZERO : discountAmount;
        Objects.requireNonNull(taxRate, "taxRate");
        if (quantity.signum() <= 0) throw new IllegalArgumentException("Quantity must be greater than zero");
        if (unitPrice.signum() < 0) throw new IllegalArgumentException("Unit price cannot be negative");
        if (discountAmount.signum() < 0) throw new IllegalArgumentException("Discount cannot be negative");
        if (taxRate.signum() < 0 || taxRate.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new IllegalArgumentException("Tax rate must be between 0 and 100");
        }
    }
}
