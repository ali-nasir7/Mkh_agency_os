package com.mkh.agencyos.billing.internal;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Exposes the package-private invoice operations to the flow test. */
public final class WiredBilling {
    public final InvoiceService service;
    public WiredBilling(InvoiceService service) { this.service = service; }
    public static InvoiceService service(org.springframework.jdbc.core.simple.JdbcClient jdbc, com.mkh.agencyos.settings.SettingsApi s, com.mkh.agencyos.clients.ClientsApi c,
            com.mkh.agencyos.audit.AuditTrail a, com.mkh.agencyos.common.time.BusinessClock clock, com.mkh.agencyos.documents.DocumentRenderer r,
            com.mkh.agencyos.files.FileStore f, com.mkh.agencyos.notifications.EmailOutbox e, org.springframework.context.ApplicationEventPublisher p) {
        return new InvoiceService(jdbc, s, c, a, clock, r, f, e, p);
    }
    public BigDecimal lineDiscount(UUID id, int index) { return service.lines(id).get(index).discountAmount(); }
    public int lineCount(UUID id) { return service.lines(id).size(); }
    public void issue(UUID id, LocalDate issue, LocalDate due, BigDecimal rate, boolean email) { service.issue(id, service.header(id).version(), issue, due, rate, email); }
    public UUID pay(UUID id, BigDecimal amount, LocalDate date, BigDecimal rate) { return service.recordPayment(id, amount, date, "BANK_TRANSFER", "ref", rate, null, null, true); }
    public void voidPayment(UUID paymentId, String reason) { service.voidPayment(paymentId, reason); }
    public UUID creditNote(UUID id, BigDecimal amount, String reason) { return service.creditNote(id, amount, reason); }
    public void cancel(UUID id, String reason) { service.cancel(id, reason); }
    public int markOverdue() { return service.markOverdue(); }
    public String status(UUID id) { return service.header(id).status(); }
    public String number(UUID id) { return service.header(id).number(); }
    public BigDecimal total(UUID id) { return service.header(id).total(); }
    public BigDecimal balance(UUID id) { return service.header(id).balance(); }
    public BigDecimal paid(UUID id) { return service.header(id).paid(); }
    public UUID pdf(UUID id) { return service.header(id).pdfFileId(); }
}
