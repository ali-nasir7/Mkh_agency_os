package com.mkh.agencyos.clients.internal;
public final class WiredClients {
    public static com.mkh.agencyos.clients.ClientsApi create(org.springframework.jdbc.core.simple.JdbcClient jdbc, com.mkh.agencyos.settings.SettingsApi s,
                                                           com.mkh.agencyos.audit.AuditTrail a) { return new ClientService(jdbc, s, a); }
}
