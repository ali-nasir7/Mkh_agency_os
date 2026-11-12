package com.mkh.agencyos.retainers.internal;

import java.util.UUID;

public final class WiredRetainers {
    public final RetainerService service;
    public WiredRetainers(RetainerService s) { this.service = s; }
    public static RetainerService service(org.springframework.jdbc.core.simple.JdbcClient jdbc, com.mkh.agencyos.settings.SettingsApi s, com.mkh.agencyos.clients.ClientsApi c,
            com.mkh.agencyos.billing.BillingApi b, com.mkh.agencyos.audit.AuditTrail a, com.mkh.agencyos.common.time.BusinessClock clock,
            com.mkh.agencyos.notifications.EmailOutbox e, com.mkh.agencyos.notifications.InAppNotifications n, com.mkh.agencyos.users.UserDirectory u) {
        return new RetainerService(jdbc, s, c, b, a, clock, e, n, u);
    }
    public UUID generate(UUID id) { return service.generateDraftIfDue(id); }
    public java.util.List<UUID> due() { return service.dueRetainerIds(); }
    public java.time.LocalDate next(UUID id) { return service.find(id).nextBillingDate(); }
    public java.math.BigDecimal amount(UUID id) { return service.find(id).monthlyAmount(); }
    public void pause(UUID id) { service.pause(id); }
    public void resume(UUID id) { service.resume(id); }
    public int renewals() { return service.renewalReminders(); }
    public String status(UUID id) { return service.find(id).status(); }
}
