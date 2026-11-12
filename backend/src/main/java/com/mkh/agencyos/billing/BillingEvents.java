package com.mkh.agencyos.billing;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Events published by billing (in-process, persisted by Spring Modulith). */
public final class BillingEvents {
    private BillingEvents() { }

    public record PaymentRecorded(UUID paymentId, UUID invoiceId, UUID clientId, String invoiceType, BigDecimal amount, String currency,
                                  BigDecimal exchangeRateToPkr, LocalDate paymentDate) { }

    public record PaymentVoided(UUID paymentId, UUID invoiceId) { }

    public record InvoiceIssued(UUID invoiceId, UUID clientId, String number) { }
}
