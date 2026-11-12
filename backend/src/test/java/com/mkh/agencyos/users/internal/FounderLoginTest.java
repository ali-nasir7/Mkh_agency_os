package com.mkh.agencyos.users.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.time.BusinessClock;
import com.mkh.agencyos.config.AppProperties;
import com.mkh.agencyos.notifications.EmailOutbox;
import com.mkh.agencyos.users.UserStatus;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Founder sign-in through the real {@link AuthService#login} rules. Regression for "INVALID_CREDENTIALS after the
 * email change": the email changed, the password did not, and the initial password stopped working the moment the
 * Founder replaced it at first sign-in.
 */
class FounderLoginTest {

    static final String EMAIL = "kashanmuhammad391@gmail.com";
    static final String CURRENT = "Current-Founder-Pass-91";
    static final String INITIAL = "Initial-Bootstrap-Pass-77";
    static final Instant NOW = Instant.parse("2026-11-10T00:00:00Z");
    static final PasswordEncoder ENCODER = new DelegatingPasswordEncoder("bcrypt", Map.of("bcrypt", new BCryptPasswordEncoder(4)));
    static final AuthService.ClientContext CTX = new AuthService.ClientContext("203.0.113.9", "test", null);

    AppUserRepository users;
    OtpChallengeRepository otps;
    EmailOutbox email;
    AuditTrail audit;
    AppUser founder;
    AuthService auth;

    /** A verified, ACTIVE Founder that has already replaced its initial password (the real account's state). */
    static AppUser activeFounder() {
        AppUser f = AppUser.founder(EMAIL, "MKH Digital Solution", ENCODER.encode(INITIAL));
        f.verifyEmail(NOW.minus(Duration.ofDays(2)));
        f.changePassword(ENCODER.encode(CURRENT), NOW.minus(Duration.ofDays(2)));
        return f;
    }

    static AuthService service(AppUserRepository users, OtpChallengeRepository otps, EmailOutbox email, AuditTrail audit) {
        AppProperties props = new AppProperties(AppProperties.Env.DEV, "http://localhost:5173", List.of(), null, null, null,
                new AppProperties.Accounts(EMAIL, "MKH", null, null, Duration.ofHours(72), Duration.ofMinutes(30), Duration.ofMinutes(10)));
        return new AuthService(users, null, null, null, null, otps, null, ENCODER, null, email, audit, mock(Throttle.class),
                new BusinessClock(Clock.fixed(NOW, ZoneOffset.UTC)), props, null);
    }

    @BeforeEach
    void setUp() {
        users = mock(AppUserRepository.class);
        otps = mock(OtpChallengeRepository.class);
        when(otps.save(any())).thenAnswer(i -> i.getArgument(0));
        email = mock(EmailOutbox.class);
        audit = mock(AuditTrail.class);
        founder = activeFounder();
        when(users.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.of(founder));
        auth = service(users, otps, email, audit);
    }

    @Test
    void correctPasswordSucceedsAndSendsTheFounderOneTimeCode() {
        AuthService.LoginResult r = auth.login(EMAIL, CURRENT, CTX);

        assertThat(r).isInstanceOf(AuthService.OtpRequired.class); // the Founder always confirms with an emailed code
        verify(email).enqueue(argThat(m -> m.templateKey().equals("otp") && m.to().equals(EMAIL)));
        assertThat(founder.isLocked(NOW)).isFalse();
    }

    @Test
    void emailIsMatchedCaseInsensitivelyAfterNormalising() {
        when(users.findByEmailIgnoreCase(any())).thenReturn(Optional.of(founder));
        assertThat(auth.login("  KashanMuhammad391@Gmail.com ", CURRENT, CTX)).isInstanceOf(AuthService.OtpRequired.class);
    }

    @Test
    void wrongPasswordIsInvalidCredentialsAndCounted() {
        assertThatThrownBy(() -> auth.login(EMAIL, "Not-The-Password-1", CTX))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.UNAUTHORIZED);
                    assertThat(e.code()).isEqualTo("INVALID_CREDENTIALS");
                });
        verify(audit).record(eq("LOGIN_FAILED"), eq("app_user"), any());
        verify(email, never()).enqueue(any());
    }

    @Test
    void theInitialPasswordNoLongerWorksOnceTheFounderChangedIt() {
        // the reported bug: FOUNDER_INITIAL_PASSWORD only seeds an empty database and is replaced at first sign-in
        assertThatThrownBy(() -> auth.login(EMAIL, INITIAL, CTX))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("INVALID_CREDENTIALS"));
    }

    @Test
    void unknownEmailIsTheSameInvalidCredentials() {
        assertThatThrownBy(() -> auth.login("hazeljones.cse@gmail.com", CURRENT, CTX))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("INVALID_CREDENTIALS"));
    }

    @Test
    void fiveFailuresLockTheAccountEvenForTheRightPassword() {
        for (int i = 0; i < AuthService.MAX_FAILED_LOGINS; i++) {
            assertThatThrownBy(() -> auth.login(EMAIL, "Not-The-Password-1", CTX)).isInstanceOf(ApiException.class);
        }
        assertThatThrownBy(() -> auth.login(EMAIL, CURRENT, CTX))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("ACCOUNT_LOCKED"));
        assertThat(founder.getStatus()).isEqualTo(UserStatus.ACTIVE); // a lock is temporary, never a status change
    }
}
