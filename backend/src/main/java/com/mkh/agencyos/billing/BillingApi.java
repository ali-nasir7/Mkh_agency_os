package com.mkh.agencyos.billing;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Invoice creation for quotations and retainers. Invoices are created as drafts; issuing needs INVOICE_MANAGE (Founder and Executive, C-34). */
public interface BillingApi {

    record NewLine(UUID serviceId, String description, BigDecimal quantity, BigDecimal unitPrice, BigDecimal discountAmount, BigDecimal taxRate,
                   UUID sourceQuotationItemId) { }

    record NewInvoice(UUID clientId, String invoiceType, UUID sourceQuotationId, UUID retainerId, LocalDate periodStart, LocalDate periodEnd,
                      UUID projectId, String currency, String discountType, BigDecimal discountValue, List<NewLine> lines, String notes) { }

    UUID createDraft(NewInvoice invoice);

    /** Tax rate for a new line when none is given: service default, otherwise company default (C-07). */
    BigDecimal resolveTaxRate(UUID serviceId, BigDecimal explicit);
}
