package com.mkh.agencyos.billing.domain;

import com.mkh.agencyos.common.money.Money;
import java.time.LocalDate;

/**
 * The only place an issued invoice's status is decided (docs/01 §6.2). Status is derived from
 * amounts and dates, never set directly through the API.
 */
public final class InvoiceStatusPolicy {

    private InvoiceStatusPolicy() { }

    /**
     * @param today business date in Asia/Karachi (A-02)
     */
    public static InvoiceStatus derive(InvoiceStatus current, Money total, Money paid, Money credited, LocalDate dueDate, LocalDate today) {
        if (current == InvoiceStatus.DRAFT || current == InvoiceStatus.CANCELLED) {
            return current;
        }
        Money balance = total.minus(paid).minus(credited);
        if (balance.isNegative()) {
            throw new IllegalStateException("Payments and credits exceed the invoice total");
        }
        if (balance.isZero()) {
            return InvoiceStatus.PAID;
        }
        if (dueDate != null && today.isAfter(dueDate)) {
            return InvoiceStatus.OVERDUE;
        }
        // a credit note alone is not a payment: the invoice stays ISSUED with a lower balance
        return paid.isPositive() ? InvoiceStatus.PARTIALLY_PAID : InvoiceStatus.ISSUED;
    }

    /** A payment may not exceed the open balance (overpayment is refused) and must be in the invoice currency. */
    public static void checkPayment(InvoiceStatus status, Money balance, Money payment) {
        if (status == InvoiceStatus.DRAFT) throw new IllegalStateException("Issue the invoice before recording a payment");
        if (status == InvoiceStatus.CANCELLED) throw new IllegalStateException("A cancelled invoice cannot receive payments");
        if (status == InvoiceStatus.PAID) throw new IllegalStateException("The invoice is already paid in full");
        if (payment.currency() != balance.currency()) throw new IllegalArgumentException("Payment currency must match the invoice currency");
        if (!payment.isPositive()) throw new IllegalArgumentException("Payment amount must be greater than zero");
        if (payment.compareTo(balance) > 0) throw new IllegalArgumentException("Payment exceeds the outstanding balance of " + balance);
    }

    /** Cancelling is only allowed while nothing has been paid or credited; otherwise use a credit note (P-21). */
    public static void checkCancel(InvoiceStatus status, Money paid, Money credited) {
        if (status == InvoiceStatus.DRAFT) throw new IllegalStateException("Delete the draft instead of cancelling it");
        if (status == InvoiceStatus.CANCELLED) throw new IllegalStateException("The invoice is already cancelled");
        if (paid.isPositive() || credited.isPositive()) {
            throw new IllegalStateException("An invoice with payments or credits cannot be cancelled; issue a credit note");
        }
    }
}
