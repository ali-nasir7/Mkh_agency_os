package com.mkh.agencyos.quotations.internal;

import com.mkh.agencyos.billing.BillingApi;
import com.mkh.agencyos.clients.ClientsApi;
import com.mkh.agencyos.common.time.BusinessClock;
import com.mkh.agencyos.documents.DocumentRenderer;
import com.mkh.agencyos.files.FileStore;
import com.mkh.agencyos.leads.LeadsApi;
import com.mkh.agencyos.notifications.EmailOutbox;
import com.mkh.agencyos.projects.ProjectsApi;
import com.mkh.agencyos.retainers.RetainersApi;
import com.mkh.agencyos.settings.SettingsApi;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

public final class WiredQuotations {
    public final QuotationService service;
    public WiredQuotations(JdbcClient jdbc, SettingsApi s, ClientsApi c, LeadsApi l, BillingApi b, RetainersApi r, ProjectsApi p, DocumentRenderer d,
                             FileStore f, EmailOutbox e, com.mkh.agencyos.audit.AuditTrail a, BusinessClock clock) {
        this.service = new QuotationService(jdbc, s, c, l, b, r, p, d, f, e, a, clock);
    }
    public record Line(String description, String billingType, String qty, String price, String discount, String tax) { }
    public UUID create(UUID leadId, UUID clientId, String currency, String discountType, String discountValue, List<Line> lines) {
        return service.create(new QuotationService.Draft(leadId, clientId, "Website and growth retainer", currency, discountType,
                discountValue == null ? null : new BigDecimal(discountValue), null, lines.stream().map(l -> new QuotationService.NewItem(null, null, l.description(),
                l.billingType(), new BigDecimal(l.qty()), new BigDecimal(l.price()), l.discount() == null ? null : new BigDecimal(l.discount()),
                l.tax() == null ? null : new BigDecimal(l.tax()), null)).toList(), null, null));
    }
    public void send(UUID id, boolean email) { service.send(id, service.header(id).version(), email); }
    public record Conversion(UUID clientId, UUID invoiceId, List<UUID> retainerIds, UUID projectId) { }
    public record Header(String number, String status, LocalDate issueDate, UUID pdfFileId, BigDecimal subtotalOneTime, BigDecimal discountTotal,
                         BigDecimal totalOneTime, BigDecimal taxMonthly, BigDecimal totalMonthly) { }
    public Conversion accept(UUID id, boolean project, UUID pm, LocalDate start) {
        var c = service.acceptAndConvert(id, project, pm, start);
        return new Conversion(c.clientId(), c.invoiceId(), c.retainerIds(), c.projectId());
    }
    public Header header(UUID id) {
        var h = service.header(id);
        return new Header(h.number(), h.status(), h.issueDate(), h.pdfFileId(), h.subtotalOneTime(), h.discountTotal(), h.totalOneTime(), h.taxMonthly(), h.totalMonthly());
    }
    public int expire() { return service.expire(); }
    public byte[] pdfPreview(UUID id, DocumentRenderer r) { return r.invoice(service.sheet(id)); }
}
