package com.mkh.agencyos.config;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Fails fast with clear messages when configuration is unsafe or incomplete (MP §6.L "validate
 * configuration during startup"). Never sends email at startup.
 */
@Component
public final class StartupChecks {

    private final AppProperties props;
    private final Environment env;

    public StartupChecks(AppProperties props, Environment env) {
        this.props = props;
        this.env = env;
        List<String> problems = check();
        if (!problems.isEmpty()) {
            throw new IllegalStateException("Configuration problems:\n - " + String.join("\n - ", problems));
        }
    }

    List<String> check() { return check(props, env); }

    static List<String> check(AppProperties props, Environment env) {
        List<String> p = new ArrayList<>();
        String key = props.jwt().signingKey();
        if (key == null || key.isBlank()) {
            p.add("JWT_SIGNING_KEY is not set (base64, at least 32 random bytes).");
        } else {
            try {
                if (Base64.getDecoder().decode(key).length < 32) p.add("JWT_SIGNING_KEY must decode to at least 32 bytes.");
            } catch (IllegalArgumentException e) {
                p.add("JWT_SIGNING_KEY must be base64.");
            }
        }
        if (props.mail().enabled()) {
            if (blank(env.getProperty("spring.mail.host"))) p.add("MAIL_HOST is required when APP_MAIL_ENABLED=true.");
            if (blank(env.getProperty("spring.mail.username"))) p.add("MAIL_USERNAME is required when APP_MAIL_ENABLED=true.");
            if (blank(env.getProperty("spring.mail.password"))) p.add("MAIL_PASSWORD is required when APP_MAIL_ENABLED=true.");
            if (blank(props.mail().from())) p.add("APP_MAIL_FROM is required when APP_MAIL_ENABLED=true.");
        }
        if (props.isProd()) {
            if (props.mail().captureSecrets()) p.add("APP_MAIL_CAPTURE_SECRETS must be false in production.");
            if (!props.mail().enabled()) p.add("APP_MAIL_ENABLED must be true in production (setup links are emailed).");
            if (blank(props.baseUrl()) || !props.baseUrl().startsWith("https://")) p.add("APP_BASE_URL must be an https:// address in production.");
            if (!env.matchesProfiles("prod")) p.add("SPRING_PROFILES_ACTIVE must include 'prod' when APP_ENV=prod (application-prod.yml would not apply).");
            List<String> origins = props.corsAllowedOrigins() == null ? List.of() : props.corsAllowedOrigins();
            if (origins.isEmpty()) p.add("APP_CORS_ALLOWED_ORIGINS must list the frontend origin in production.");
            for (String o : origins) {
                if (o == null || !o.startsWith("https://") || o.contains("*") || o.contains("localhost") || o.contains("127.0.0.1") || o.endsWith("/")) {
                    p.add("APP_CORS_ALLOWED_ORIGINS entries must be exact https:// origins without wildcards, localhost or a trailing slash (got: " + o + ").");
                }
            }
            if (!blank(props.baseUrl()) && !origins.contains(origin(props.baseUrl()))) {
                p.add("APP_CORS_ALLOWED_ORIGINS must include the origin of APP_BASE_URL.");
            }
            if (env.getProperty("springdoc.api-docs.enabled", Boolean.class, true) || env.getProperty("springdoc.swagger-ui.enabled", Boolean.class, true)) {
                p.add("OpenAPI/Swagger must be disabled in production (springdoc.*.enabled=false).");
            }
            String root = props.files() == null ? null : props.files().localRoot();
            if (blank(root) || !(root.startsWith("/") || root.matches("^[A-Za-z]:[\\\\/].*"))) {
                p.add("FILE_STORAGE_LOCAL_ROOT must be an absolute path on persistent storage in production.");
            }
        }
        if (blank(props.accounts().founderEmail())) p.add("FOUNDER_EMAIL is not set.");
        return p;
    }

    @EventListener(ApplicationReadyEvent.class)
    void ready() {
        // Configuration was validated in the constructor; nothing is sent at startup.
    }

    private static boolean blank(String s) { return s == null || s.isBlank(); }

    /** scheme://host[:port] of a URL, as a browser sends it in the Origin header. */
    public static String origin(String url) {
        try {
            java.net.URI u = java.net.URI.create(url.trim());
            return u.getScheme() + "://" + u.getHost() + (u.getPort() == -1 ? "" : ":" + u.getPort());
        } catch (IllegalArgumentException e) {
            return "";
        }
    }
}
