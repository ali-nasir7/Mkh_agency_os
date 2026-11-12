package com.mkh.agencyos.users.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.time.BusinessClock;
import com.mkh.agencyos.config.AppProperties;
import com.mkh.agencyos.users.Role;
import com.mkh.agencyos.users.UserStatus;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * {@link AuthService#devVerifyEmail} exists only so local testing is not blocked by SMTP (docs/05 §5).
 * It must refuse to run outside {@code APP_ENV=dev} even if something other than {@link DevController}
 * reaches it, and it must not weaken any other account rule (status transitions and
 * must-change-password stay exactly what {@link AuthService#verifyEmail} already produces for a real link).
 */
class AuthServiceDevVerifyEmailTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final PasswordEncoder NOOP_ENCODER = new PasswordEncoder() {
        @Override public String encode(CharSequence raw) { return raw.toString(); }
        @Override public boolean matches(CharSequence raw, String encoded) { return raw.toString().equals(encoded); }
    };

    private static AuthService service(AppProperties.Env env, AppUserRepository users, UserDirectoryService directory, AuditTrail audit) {
        AppProperties props = new AppProperties(env, "http://localhost:5173", List.of(), null, null, null, null);
        BusinessClock clock = new BusinessClock(Clock.fixed(NOW, ZoneOffset.UTC));
        return new AuthService(users, null, null, null, null, null, null, NOOP_ENCODER, null, null, audit, null, clock, props, directory);
    }

    @Test
    void refusedWhenNotDev_prod() {
        AppUserRepository users = mock(AppUserRepository.class);
        AuthService auth = service(AppProperties.Env.PROD, users, null, null);

        assertThatThrownBy(() -> auth.devVerifyEmail("founder@example.com"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.FORBIDDEN));
        verifyNoInteractions(users); // refused before ever looking the account up
    }

    @Test
    void refusedWhenNotDev_test() {
        AppUserRepository users = mock(AppUserRepository.class);
        AuthService auth = service(AppProperties.Env.TEST, users, null, null);

        assertThatThrownBy(() -> auth.devVerifyEmail("founder@example.com"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.FORBIDDEN));
        verifyNoInteractions(users);
    }

    @Test
    void unknownAccountNotFoundInDev() {
        AppUserRepository users = mock(AppUserRepository.class);
        when(users.findByEmailIgnoreCase("ghost@example.com")).thenReturn(Optional.empty());
        AuthService auth = service(AppProperties.Env.DEV, users, null, noopAudit());

        assertThatThrownBy(() -> auth.devVerifyEmail("ghost@example.com")).isInstanceOf(ApiException.class);
    }

    @Test
    void verifiesPendingFounderWithoutTouchingPasswordRequirement() {
        AppUser founder = AppUser.founder("founder@example.com", "Founder", "hashed");
        assertThat(founder.getStatus()).isEqualTo(UserStatus.PENDING_VERIFICATION);
        assertThat(founder.isMustChangePassword()).isTrue();

        AppUserRepository users = mock(AppUserRepository.class);
        when(users.findByEmailIgnoreCase("founder@example.com")).thenReturn(Optional.of(founder));
        UserDirectoryService directory = new UserDirectoryService(users);
        List<String> recorded = new ArrayList<>();
        AuthService auth = service(AppProperties.Env.DEV, users, directory, recordingAudit(recorded));

        auth.devVerifyEmail("FOUNDER@EXAMPLE.COM"); // case-insensitive, like the token-based path

        assertThat(founder.getEmailVerifiedAt()).isEqualTo(NOW);
        assertThat(founder.getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(founder.isMustChangePassword()).isTrue(); // first-login password change is untouched
        assertThat(founder.getRole()).isEqualTo(Role.FOUNDER);
        assertThat(recorded).containsExactly("DEV_EMAIL_VERIFIED");
    }

    @Test
    void secondCallIsANoOp() {
        AppUser founder = AppUser.founder("founder@example.com", "Founder", "hashed");
        founder.verifyEmail(NOW.minusSeconds(60));
        Instant verifiedAt = founder.getEmailVerifiedAt();

        AppUserRepository users = mock(AppUserRepository.class);
        when(users.findByEmailIgnoreCase("founder@example.com")).thenReturn(Optional.of(founder));
        UserDirectoryService directory = new UserDirectoryService(users);
        List<String> recorded = new ArrayList<>();
        AuthService auth = service(AppProperties.Env.DEV, users, directory, recordingAudit(recorded));

        auth.devVerifyEmail("founder@example.com");

        assertThat(founder.getEmailVerifiedAt()).isEqualTo(verifiedAt); // unchanged
        assertThat(recorded).isEmpty(); // nothing new happened
    }

    private static AuditTrail noopAudit() {
        return new AuditTrail() {
            @Override public void record(String action, String entityType, Object entityId, Map<String, ?> before, Map<String, ?> after) { }
            @Override public void activity(String entityType, UUID entityId, String type, Map<String, ?> payload) { }
        };
    }

    private static AuditTrail recordingAudit(List<String> into) {
        return new AuditTrail() {
            @Override public void record(String action, String entityType, Object entityId, Map<String, ?> before, Map<String, ?> after) { into.add(action); }
            @Override public void activity(String entityType, UUID entityId, String type, Map<String, ?> payload) { }
        };
    }
}
