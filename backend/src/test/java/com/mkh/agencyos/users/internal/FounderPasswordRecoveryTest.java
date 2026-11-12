package com.mkh.agencyos.users.internal;

import static com.mkh.agencyos.users.internal.FounderLoginTest.CTX;
import static com.mkh.agencyos.users.internal.FounderLoginTest.CURRENT;
import static com.mkh.agencyos.users.internal.FounderLoginTest.EMAIL;
import static com.mkh.agencyos.users.internal.FounderLoginTest.ENCODER;
import static com.mkh.agencyos.users.internal.FounderLoginTest.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.time.BusinessClock;
import com.mkh.agencyos.config.AppProperties;
import com.mkh.agencyos.notifications.EmailOutbox;
import com.mkh.agencyos.users.Role;
import com.mkh.agencyos.users.UserStatus;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class FounderPasswordRecoveryTest {

    static final String TEMPORARY = "Temporary-Recovery-Pass-42";

    AppUserRepository users;
    RefreshTokenRepository refreshTokens;
    AuditTrail audit;
    AppUser founder;

    @BeforeEach
    void setUp() {
        users = mock(AppUserRepository.class);
        refreshTokens = mock(RefreshTokenRepository.class);
        audit = mock(AuditTrail.class);
        founder = FounderLoginTest.activeFounder();
        founder.recordFailedLogin(NOW, 1, Duration.ofMinutes(15)); // locked out, like the real account
        when(users.findFirstByRole(Role.FOUNDER)).thenReturn(Optional.of(founder));
    }

    private FounderPasswordRecovery recovery(String id, String password, boolean used) {
        AppProperties props = new AppProperties(AppProperties.Env.DEV, "http://localhost:5173", List.of(), null, null, null,
                new AppProperties.Accounts(EMAIL, "MKH", password, null, Duration.ofHours(72), Duration.ofMinutes(30), Duration.ofMinutes(10)));
        return new FounderPasswordRecovery(users, refreshTokens, ENCODER, audit, mock(UserDirectoryService.class), null,
                new BusinessClock(Clock.fixed(NOW, ZoneOffset.UTC)), props, id) {
            @Override boolean alreadyUsed(String recoveryId) { return used; }
        };
    }

    @Test
    void offByDefault() {
        recovery("", TEMPORARY, false).run(null);
        verifyNoInteractions(users, refreshTokens, audit);
        assertThat(ENCODER.matches(CURRENT, founder.getPasswordHash())).isTrue();
    }

    @Test
    void resetsOnlyThePasswordAndForcesAChange() {
        String emailBefore = founder.getEmail();
        recovery("recovery-2026-11-10", TEMPORARY, false).run(null);

        assertThat(ENCODER.matches(TEMPORARY, founder.getPasswordHash())).isTrue();
        assertThat(ENCODER.matches(CURRENT, founder.getPasswordHash())).isFalse();
        assertThat(founder.isMustChangePassword()).isTrue();
        assertThat(founder.isLocked(NOW)).isFalse();
        // identity, role, status and verification are untouched
        assertThat(founder.getEmail()).isEqualTo(emailBefore);
        assertThat(founder.getRole()).isEqualTo(Role.FOUNDER);
        assertThat(founder.getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(founder.getEmailVerifiedAt()).isNotNull();
        verify(refreshTokens).revokeAllForUser(any(), eq(NOW), eq("FOUNDER_PASSWORD_RECOVERY"));

        @SuppressWarnings("unchecked") ArgumentCaptor<Map<String, ?>> after = ArgumentCaptor.forClass(Map.class);
        verify(audit).record(eq(FounderPasswordRecovery.AUDIT_ACTION), eq("app_user"), any(), isNull(), after.capture());
        Map<String, Object> audited = Map.copyOf(after.getValue());
        assertThat(audited).containsEntry("recoveryId", "recovery-2026-11-10");
        assertThat(audited.values()).noneMatch(v -> String.valueOf(v).contains(TEMPORARY)); // nothing secret audited
    }

    @Test
    void afterRecoveryTheTemporaryPasswordSignsInButStillNeedsTheEmailedCode() {
        recovery("recovery-2026-11-10", TEMPORARY, false).run(null);
        when(users.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.of(founder));
        OtpChallengeRepository otps = mock(OtpChallengeRepository.class);
        when(otps.save(any())).thenAnswer(i -> i.getArgument(0));
        AuthService auth = FounderLoginTest.service(users, otps, mock(EmailOutbox.class), mock(AuditTrail.class));

        assertThat(auth.login(EMAIL, TEMPORARY, CTX)).isInstanceOf(AuthService.OtpRequired.class);
        assertThatThrownBy(() -> auth.login(EMAIL, CURRENT, CTX))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("INVALID_CREDENTIALS"));
    }

    @Test
    void aUsedRecoveryIdNeverResetsAgain() {
        recovery("recovery-2026-11-10", TEMPORARY, true).run(null);
        assertThat(ENCODER.matches(CURRENT, founder.getPasswordHash())).isTrue();
        verify(audit, never()).record(any(), any(), any(), any(), anyMap());
        verifyNoInteractions(refreshTokens);
    }

    @Test
    void refusesAWeakTemporaryPasswordWithoutChangingAnything() {
        assertThatThrownBy(() -> recovery("recovery-2026-11-10", "short", false).run(null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Nothing was changed");
        assertThatThrownBy(() -> recovery("recovery-2026-11-10", null, false).run(null)).isInstanceOf(IllegalStateException.class);
        assertThat(ENCODER.matches(CURRENT, founder.getPasswordHash())).isTrue();
        verifyNoInteractions(refreshTokens, audit);
    }

    @Test
    void refusesAMalformedRecoveryId() {
        assertThatThrownBy(() -> recovery("x", TEMPORARY, false).run(null)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> recovery("has spaces in it", TEMPORARY, false).run(null)).isInstanceOf(IllegalStateException.class);
        assertThat(ENCODER.matches(CURRENT, founder.getPasswordHash())).isTrue();
    }

    @Test
    void doesNothingOnAnEmptyDatabase() {
        when(users.findFirstByRole(Role.FOUNDER)).thenReturn(Optional.empty());
        recovery("recovery-2026-11-10", TEMPORARY, false).run(null);
        verifyNoInteractions(refreshTokens, audit);
    }
}
