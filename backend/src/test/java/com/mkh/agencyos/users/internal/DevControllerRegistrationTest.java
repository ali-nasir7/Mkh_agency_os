package com.mkh.agencyos.users.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.common.time.BusinessClock;
import com.mkh.agencyos.config.AppProperties;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * {@link DevController} must only ever be registered when {@code APP_ENV=dev} (docs/05 §5) — it is
 * never merely unauthenticated in other environments, it does not exist as a bean at all, so there
 * is nothing an attacker (or a mistaken client) could call in test or production.
 */
class DevControllerRegistrationTest {

    private static final PasswordEncoder NOOP_ENCODER = new PasswordEncoder() {
        @Override public String encode(CharSequence raw) { return raw.toString(); }
        @Override public boolean matches(CharSequence raw, String encoded) { return raw.toString().equals(encoded); }
    };

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(AuthServiceStub.class, DevController.class);

    @Test
    void registeredOnlyWhenAppEnvIsDev() {
        runner.withPropertyValues("app.env=dev").run(ctx -> assertThat(ctx).hasSingleBean(DevController.class));
    }

    @Test
    void absentInTest() {
        runner.withPropertyValues("app.env=test").run(ctx -> assertThat(ctx).doesNotHaveBean(DevController.class));
    }

    @Test
    void absentInProd() {
        runner.withPropertyValues("app.env=prod").run(ctx -> assertThat(ctx).doesNotHaveBean(DevController.class));
    }

    @Test
    void absentWhenAppEnvIsNotSetAtAll() {
        runner.run(ctx -> assertThat(ctx).doesNotHaveBean(DevController.class)); // fails closed, not open
    }

    @Configuration
    static class AuthServiceStub {
        @Bean
        AuthService authService() {
            AppProperties props = new AppProperties(AppProperties.Env.DEV, "http://localhost:5173", List.of(), null, null, null, null);
            BusinessClock clock = new BusinessClock(Clock.systemUTC());
            AuditTrail audit = new AuditTrail() {
                @Override public void record(String action, String entityType, Object entityId, Map<String, ?> before, Map<String, ?> after) { }
                @Override public void activity(String entityType, UUID entityId, String type, Map<String, ?> payload) { }
            };
            return new AuthService(null, null, null, null, null, null, null, NOOP_ENCODER, null, null, audit, null, clock, props, null);
        }
    }
}
