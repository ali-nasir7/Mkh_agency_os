package com.mkh.agencyos.projects.internal;
public final class WiredProjects {
    public static com.mkh.agencyos.projects.ProjectsApi create(org.springframework.jdbc.core.simple.JdbcClient jdbc, com.mkh.agencyos.settings.SettingsApi s,
                                                             com.mkh.agencyos.audit.AuditTrail a) { return new ProjectService(jdbc, s, a); }
}
