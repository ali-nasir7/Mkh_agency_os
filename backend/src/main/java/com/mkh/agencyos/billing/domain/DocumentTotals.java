package com.mkh.agencyos.billing.domain;

import com.mkh.agencyos.common.money.Money;
import java.util.List;

/**
 * Calculated amounts for a document. {@code subtotal} is before any discount;
 * {@code total = subtotal - discountTotal + taxTotal}.
 */
public record DocumentTotals(List<LineAmounts> lines, Money subtotal, Money discountTotal, Money taxTotal, Money total) {

    /** Per-line result. {@code lineSubtotal} is after the line's share of every discount, before tax. */
    public record LineAmounts(Money gross, Money discount, Money lineSubtotal, Money lineTax, Money lineTotal) { }
}
