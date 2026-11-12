package com.mkh.agencyos.retainers;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Retainer creation for quotation conversion (docs/01 §6.3). */
public interface RetainersApi {

    record NewRetainer(UUID clientId, UUID serviceId, UUID packageId, UUID sourceQuotationId, UUID sourceQuotationItemId, String title,
                       String currency, BigDecimal monthlyAmount, BigDecimal taxRate, int billingDay, LocalDate startDate, LocalDate renewalDate) { }

    UUID create(NewRetainer retainer);
}
