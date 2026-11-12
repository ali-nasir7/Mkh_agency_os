package com.mkh.agencyos.billing.internal;

import java.util.List;
import java.util.UUID;

/** Drives the package-private portal billing controller from the flow test; returns plain values. */
public final class WiredPortalBilling {
    private final PortalBillingController c;
    public WiredPortalBilling(org.springframework.jdbc.core.simple.JdbcClient jdbc, com.mkh.agencyos.growthpartners.PortalScope scope, InvoiceService invoices,
                                com.mkh.agencyos.documents.DocumentRenderer r, com.mkh.agencyos.files.FileStore files) {
        c = new PortalBillingController(jdbc, scope, invoices, r, files);
    }
    public List<String> invoiceNumbers() { return c.invoices().stream().map(PortalBillingController.InvoiceCard::number).toList(); }
    public List<String> paymentReferences(UUID invoiceId) { return c.invoice(invoiceId).payments().stream().map(PortalBillingController.Payment::reference).toList(); }
    public List<UUID> paymentIds() { return c.payments().stream().map(PortalBillingController.Payment::id).toList(); }
    public byte[] proof(UUID paymentId) throws java.io.IOException { return c.proof(paymentId).getBody().getInputStream().readAllBytes(); }
    public byte[] pdf(UUID invoiceId) throws java.io.IOException {
        Object body = c.pdf(invoiceId).getBody();
        return body instanceof byte[] b ? b : ((org.springframework.core.io.InputStreamResource) body).getInputStream().readAllBytes();
    }
}
