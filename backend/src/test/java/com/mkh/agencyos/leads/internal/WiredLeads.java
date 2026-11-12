package com.mkh.agencyos.leads.internal;
public final class WiredLeads {
    public static com.mkh.agencyos.leads.LeadsApi create(org.springframework.jdbc.core.simple.JdbcClient jdbc, com.mkh.agencyos.clients.ClientsApi c,
                                                       com.mkh.agencyos.audit.AuditTrail a) { return new LeadService(jdbc, c, a); }
}
