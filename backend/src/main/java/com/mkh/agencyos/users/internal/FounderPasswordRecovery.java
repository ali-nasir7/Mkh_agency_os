package com.mkh.agencyos.users.internal;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.time.BusinessClock;
import com.mkh.agencyos.config.AppProperties;
import com.mkh.agencyos.users.Role;
import java.time.Instant;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Break-glass reset of an EXISTING Founder's password, for when the Founder can neither sign in nor receive the
 * "forgot password" email. Off unless the operator sets FOUNDER_PASSWORD_RECOVERY_ID; requires server access.
 *
 * <ul>
 *   <li>Runs once per recovery id: the id is recorded in the append-only audit log and a used id is ignored, so
 *       restarting with the variable still set never resets again. A new reset needs a new id.</li>
 *   <li>The new password is FOUNDER_INITIAL_PASSWORD and must pass the normal password policy. It is temporary:
 *       the Founder must change it at the next sign-in, which still needs the emailed one-time code.</li>
 *   <li>The account keeps its id, email, role, status, verification and every related record. Sessions are
 *       revoked and the lockout is cleared. Nothing secret is logged or audited.</li>
 * </ul>
 */
@Component
class FounderPasswordRecovery implements ApplicationRunner {

    static final String AUDIT_ACTION = "FOUNDER_PASSWORD_RECOVERED";
    private static final Logger log = LoggerFactory.getLogger(FounderPasswordRecovery.class);

    private final AppUserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwords;
    private final AuditTrail audit;
    private final UserDirectoryService directory;
    private final JdbcClient jdbc;
    private final BusinessClock clock;
    private final AppProperties props;
    private final String recoveryId;

    FounderPasswordRecovery(AppUserRepository users, RefreshTokenRepository refreshTokens, PasswordEncoder passwords, AuditTrail audit,
                            UserDirectoryService directory, JdbcClient jdbc, BusinessClock clock, AppProperties props,
                            @Value("${app.accounts.founder-password-recovery-id:}") String recoveryId) {
        this.users = users; this.refreshTokens = refreshTokens; this.passwords = passwords; this.audit = audit;
        this.directory = directory; this.jdbc = jdbc; this.clock = clock; this.props = props;
        this.recoveryId = recoveryId == null ? "" : recoveryId.trim();
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (recoveryId.isEmpty()) return;
        if (!recoveryId.matches("[A-Za-z0-9._:-]{8,64}")) {
            throw new IllegalStateException("FOUNDER_PASSWORD_RECOVERY_ID must be 8-64 characters of letters, digits and . _ : -");
        }
        AppUser founder = users.findFirstByRole(Role.FOUNDER).orElse(null);
        if (founder == null) {
            log.info("FOUNDER_PASSWORD_RECOVERY_ID is set but no Founder exists yet; nothing to recover.");
            return;
        }
        if (alreadyUsed(recoveryId)) {
            log.warn("Founder password recovery id was already used; nothing changed. Remove FOUNDER_PASSWORD_RECOVERY_ID from the environment.");
            return;
        }
        String temporary = props.accounts().founderInitialPassword();
        try {
            PasswordPolicy.check(temporary, founder.getEmail());
        } catch (ApiException e) {
            throw new IllegalStateException("Founder password recovery refused: FOUNDER_INITIAL_PASSWORD does not meet the password policy ("
                    + (e.fieldErrors().isEmpty() ? e.getMessage() : e.fieldErrors().get(0).message()) + "). Nothing was changed.");
        }
        Instant now = clock.now();
        founder.resetPasswordByOperator(passwords.encode(temporary), now);
        users.save(founder);
        int revoked = refreshTokens.revokeAllForUser(founder.getId(), now, "FOUNDER_PASSWORD_RECOVERY");
        directory.evict(founder.getId());
        audit.record(AUDIT_ACTION, "app_user", founder.getId(), null,
                Map.of("recoveryId", recoveryId, "changeRequiredAtNextSignIn", true, "sessionsRevoked", revoked));
        log.warn("Founder password was reset from FOUNDER_INITIAL_PASSWORD (recovery id {}). Sign in and choose a new password, then remove "
                + "FOUNDER_PASSWORD_RECOVERY_ID and FOUNDER_INITIAL_PASSWORD from the environment.", recoveryId);
    }

    boolean alreadyUsed(String id) {
        return jdbc.sql("SELECT count(*) FROM audit_log WHERE action = :action AND after_data ->> 'recoveryId' = :id")
                .param("action", AUDIT_ACTION).param("id", id).query(Long.class).single() > 0;
    }
}
