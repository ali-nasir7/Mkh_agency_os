package com.mkh.agencyos.settings.internal;
public final class WiredSettings {
    public static com.mkh.agencyos.settings.SettingsApi create(org.springframework.jdbc.core.simple.JdbcClient jdbc) { return new SettingsService(jdbc); }
}
