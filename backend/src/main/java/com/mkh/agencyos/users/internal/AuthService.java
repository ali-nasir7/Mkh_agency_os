package com.mkh.agencyos.users.internal;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.ids.Ids;
import com.mkh.agencyos.common.security.Tokens;
import com.mkh.agencyos.common.time.BusinessClock;
import com.mkh.agencyos.config.AppProperties;
import com.mkh.agencyos.notifications.EmailMessage;
import com.mkh.agencyos.notifications.EmailOutbox;
import com.mkh.agencyos.users.AccessLevel;
import com.mkh.agencyos.users.Role;
import com.mkh.agencyos.users.UserStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** All sign-in, session and credential flows (docs/05 §5). Secrets are never logged or stored in plaintext. */
@Service
@Transactional
public class AuthService {

    static final int MAX_FAILED_LOGINS = 5;
    static final Duration LOCK_DURATION = Duration.ofMinutes(15);

    public record ClientContext(String ip, String userAgent, String deviceId) { }

    public sealed interface LoginResult permits Authenticated, OtpRequired, VerificationRequired { }
    public record Authenticated(String accessToken, String refreshToken) implements LoginResult { }
    public record OtpRequired(UUID challengeId, String maskedEmail) implements LoginResult { }
    public record VerificationRequired(String maskedEmail) implements LoginResult { }

    public record SessionView(UUID id, String userAgent, Instant issuedAt, Instant lastUsedAt, boolean current) { }
    public record InvitationView(String email, String fullName, Role role, Instant expiresAt) { }

    private final AppUserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final InvitationRepository invitations;
    private final PasswordResetTokenRepository resets;
    private final EmailVerificationTokenRepository verifications;
    private final OtpChallengeRepository otps;
    private final KnownDeviceRepository devices;
    private final PasswordEncoder passwords;
    private final JwtIssuer jwt;
    private final EmailOutbox email;
    private final AuditTrail audit;
    private final Throttle throttle;
    private final BusinessClock clock;
    private final AppProperties props;
    private final UserDirectoryService directory;
    /** Real hash of a throwaway value, used to keep timing equal when an account does not exist. */
    private final String dummyHash;

    public AuthService(AppUserRepository users, RefreshTokenRepository refreshTokens, InvitationRepository invitations,
                       PasswordResetTokenRepository resets, EmailVerificationTokenRepository verifications, OtpChallengeRepository otps,
                       KnownDeviceRepository devices, PasswordEncoder passwords, JwtIssuer jwt, EmailOutbox email, AuditTrail audit,
                       Throttle throttle, BusinessClock clock, AppProperties props, UserDirectoryService directory) {
        this.users = users; this.refreshTokens = refreshTokens; this.invitations = invitations; this.resets = resets;
        this.verifications = verifications; this.otps = otps; this.devices = devices; this.passwords = passwords; this.jwt = jwt;
        this.email = email; this.audit = audit; this.throttle = throttle; this.clock = clock; this.props = props; this.directory = directory;
        this.dummyHash = passwords.encode(Tokens.newToken());
    }

    // ---- Sign in --------------------------------------------------------------------------------

    @Transactional(noRollbackFor = ApiException.class)
    public LoginResult login(String rawEmail, String password, ClientContext ctx) {
        String emailAddr = normalise(rawEmail);
        throttle.check("login-ip:" + ctx.ip(), 20);
        throttle.check("login-email:" + emailAddr, 10);
        Instant now = clock.now();
        Optional<AppUser> found = users.findByEmailIgnoreCase(emailAddr);
        if (found.isEmpty() || found.get().getPasswordHash() == null) {
            passwords.matches(password, dummyHash); // same timing whether or not the account exists
            audit.record("LOGIN_FAILED", "app_user", null, null, Map.of("reason", "unknown_or_unset"));
            throw invalidCredentials();
        }
        AppUser user = found.get();
        if (user.isLocked(now)) {
            throw new ApiException(HttpStatus.LOCKED, "ACCOUNT_LOCKED", "Too many failed attempts. Try again in 15 minutes or reset your password.");
        }
        if (!passwords.matches(password, user.getPasswordHash())) {
            user.recordFailedLogin(now, MAX_FAILED_LOGINS, LOCK_DURATION);
            audit.record(user.isLocked(now) ? "ACCOUNT_LOCKED" : "LOGIN_FAILED", "app_user", user.getId());
            throw invalidCredentials();
        }
        if (user.getStatus() == UserStatus.SUSPENDED || user.getStatus() == UserStatus.DEACTIVATED) {
            audit.record("LOGIN_REFUSED_DISABLED", "app_user", user.getId());
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "This account is suspended. Contact the Founder.");
        }
        if (user.getEmailVerifiedAt() == null) {
            sendVerification(user, now);
            return new VerificationRequired(mask(user.getEmail()));
        }
        if (needsOtp(user, ctx)) {
            String code = Tokens.newOtp();
            OtpChallenge challenge = otps.save(new OtpChallenge(user.getId(), "LOGIN", Tokens.sha256(code), now.plus(props.accounts().otpTtl())));
            email.enqueue(new EmailMessage("otp", user.getEmail(), Map.of("name", user.getFullName(), "code", code,
                    "minutes", props.accounts().otpTtl().toMinutes()), "otp:" + challenge.getId(), true, "app_user", user.getId()));
            return new OtpRequired(challenge.getId(), mask(user.getEmail()));
        }
        return startSession(user, ctx, now);
    }

    @Transactional(noRollbackFor = ApiException.class)
    public Authenticated verifyOtp(UUID challengeId, String code, ClientContext ctx) {
        throttle.check("otp-ip:" + ctx.ip(), 20);
        Instant now = clock.now();
        OtpChallenge challenge = otps.findById(challengeId).orElseThrow(AuthService::invalidCode);
        if (!challenge.usable(now)) throw new ApiException(HttpStatus.BAD_REQUEST, "OTP_EXPIRED", "This code has expired. Sign in again to get a new one.");
        if (!Tokens.hashEquals(challenge.getCodeHash(), Tokens.sha256(code == null ? "" : code.trim()))) {
            challenge.failedAttempt();
            throw invalidCode();
        }
        challenge.consume(now);
        AppUser user = users.findById(challenge.getUserId()).orElseThrow(AuthService::invalidCode);
        if (user.getStatus() != UserStatus.ACTIVE) throw new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "This account is suspended. Contact the Founder.");
        rememberDevice(user, ctx, now);
        return startSession(user, ctx, now);
    }

    private boolean needsOtp(AppUser user, ClientContext ctx) {
        if (user.getRole() == Role.FOUNDER || user.getAccessLevel() == AccessLevel.EXECUTIVE) return true;
        return ctx.deviceId() == null || devices.findByUserIdAndDeviceHash(user.getId(), deviceHash(user, ctx)).isEmpty();
    }

    private void rememberDevice(AppUser user, ClientContext ctx, Instant now) {
        if (ctx.deviceId() == null) return;
        String hash = deviceHash(user, ctx);
        devices.findByUserIdAndDeviceHash(user.getId(), hash).ifPresentOrElse(d -> d.seen(now), () -> devices.save(new KnownDevice(user.getId(), hash)));
    }

    private static String deviceHash(AppUser user, ClientContext ctx) { return Tokens.sha256(user.getId() + ":" + ctx.deviceId()); }

    private Authenticated startSession(AppUser user, ClientContext ctx, Instant now) {
        user.recordSuccessfulLogin(now);
        String refresh = Tokens.newToken();
        refreshTokens.save(new RefreshToken(user.getId(), Ids.newId(), Tokens.sha256(refresh), now, now.plus(props.jwt().refreshTtl()),
                ctx.userAgent(), ctx.ip() == null ? null : Tokens.sha256(ctx.ip())));
        audit.record("LOGIN_SUCCEEDED", "app_user", user.getId());
        return new Authenticated(jwt.issue(user, now), refresh);
    }

    // ---- Sessions --------------------------------------------------------------------------------

    /** Rotates the refresh token. Reusing an already-rotated token revokes the whole session family. */
    @Transactional(noRollbackFor = ApiException.class)
    public Authenticated refresh(String refreshToken, ClientContext ctx) {
        if (refreshToken == null || refreshToken.isBlank()) throw sessionEnded();
        throttle.check("refresh-ip:" + ctx.ip(), 60);
        Instant now = clock.now();
        RefreshToken current = refreshTokens.findByTokenHash(Tokens.sha256(refreshToken)).orElseThrow(AuthService::sessionEnded);
        if (current.getRevokedAt() != null) {
            if ("ROTATED".equals(current.getRevokeReason())) {
                refreshTokens.revokeFamily(current.getFamilyId(), now, "REUSE_DETECTED");
                audit.record("SESSION_REUSE_DETECTED", "app_user", current.getUserId());
            }
            throw sessionEnded();
        }
        if (!current.usable(now)) throw sessionEnded();
        AppUser user = users.findById(current.getUserId()).orElseThrow(AuthService::sessionEnded);
        if (user.getStatus() != UserStatus.ACTIVE) {
            refreshTokens.revokeFamily(current.getFamilyId(), now, "ACCOUNT_DISABLED");
            throw sessionEnded();
        }
        String next = Tokens.newToken();
        RefreshToken rotated = refreshTokens.save(new RefreshToken(user.getId(), current.getFamilyId(), Tokens.sha256(next), now,
                current.getExpiresAt(), ctx.userAgent(), ctx.ip() == null ? null : Tokens.sha256(ctx.ip())));
        current.rotatedTo(rotated.getId(), now);
        return new Authenticated(jwt.issue(user, now), next);
    }

    public void logout(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) return;
        refreshTokens.findByTokenHash(Tokens.sha256(refreshToken)).ifPresent(t -> {
            refreshTokens.revokeFamily(t.getFamilyId(), clock.now(), "LOGOUT");
            audit.record("LOGOUT", "app_user", t.getUserId());
        });
    }

    @Transactional(readOnly = true)
    public List<SessionView> sessions(UUID userId, String currentRefreshToken) {
        UUID currentFamily = familyOf(currentRefreshToken);
        Map<UUID, RefreshToken> latestPerFamily = new LinkedHashMap<>();
        refreshTokens.findByUserIdAndRevokedAtIsNullAndExpiresAtAfterOrderByLastUsedAtDesc(userId, clock.now())
                .forEach(t -> latestPerFamily.putIfAbsent(t.getFamilyId(), t));
        return latestPerFamily.values().stream()
                .sorted(Comparator.comparing(RefreshToken::getLastUsedAt).reversed())
                .map(t -> new SessionView(t.getFamilyId(), t.getUserAgent(), t.getIssuedAt(), t.getLastUsedAt(), t.getFamilyId().equals(currentFamily)))
                .toList();
    }

    public void revokeSession(UUID userId, UUID familyId) {
        boolean owns = refreshTokens.findByUserIdAndRevokedAtIsNullAndExpiresAtAfterOrderByLastUsedAtDesc(userId, clock.now()).stream()
                .anyMatch(t -> t.getFamilyId().equals(familyId));
        if (!owns) throw ApiException.notFound("Session");
        refreshTokens.revokeFamily(familyId, clock.now(), "REVOKED_BY_USER");
        audit.record("SESSION_REVOKED", "app_user", userId);
    }

    public void revokeAllSessions(UUID userId, String reason) {
        refreshTokens.revokeAllForUser(userId, clock.now(), reason);
        directory.evict(userId);
    }

    private UUID familyOf(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) return null;
        return refreshTokens.findByTokenHash(Tokens.sha256(refreshToken)).map(RefreshToken::getFamilyId).orElse(null);
    }

    // ---- Passwords --------------------------------------------------------------------------------

    public void changePassword(UUID userId, String current, String next, String currentRefreshToken) {
        AppUser user = users.findById(userId).orElseThrow(() -> ApiException.notFound("Account"));
        if (!passwords.matches(current, user.getPasswordHash())) throw ApiException.field("currentPassword", "The current password is not correct.");
        if (passwords.matches(next, user.getPasswordHash())) throw ApiException.field("newPassword", "Choose a password different from the current one.");
        PasswordPolicy.check(next, user.getEmail(), "newPassword");
        Instant now = clock.now();
        user.changePassword(passwords.encode(next), now);
        UUID keep = familyOf(currentRefreshToken);
        refreshTokens.findByUserIdAndRevokedAtIsNullAndExpiresAtAfterOrderByLastUsedAtDesc(userId, now).stream()
                .filter(t -> !t.getFamilyId().equals(keep)).forEach(t -> t.revoke(now, "PASSWORD_CHANGED"));
        audit.record("PASSWORD_CHANGED", "app_user", userId);
    }

    /** Always succeeds from the caller's point of view, so it does not reveal which emails exist. */
    public void forgotPassword(String rawEmail, String ip) {
        String emailAddr = normalise(rawEmail);
        throttle.check("forgot-ip:" + ip, 10);
        throttle.check("forgot-email:" + emailAddr, 3);
        users.findByEmailIgnoreCase(emailAddr).filter(u -> u.getStatus() == UserStatus.ACTIVE || u.getStatus() == UserStatus.PENDING_VERIFICATION)
                .ifPresent(u -> {
                    Instant now = clock.now();
                    resets.invalidateAll(u.getId(), now);
                    String token = Tokens.newToken();
                    resets.save(new PasswordResetToken(u.getId(), Tokens.sha256(token), now.plus(props.accounts().passwordResetTtl())));
                    email.enqueue(new EmailMessage("password-reset", u.getEmail(), Map.of("name", u.getFullName(),
                            "link", props.baseUrl() + "/reset-password?token=" + token, "minutes", props.accounts().passwordResetTtl().toMinutes()),
                            "reset:" + Tokens.sha256(token), true, "app_user", u.getId()));
                    audit.record("PASSWORD_RESET_REQUESTED", "app_user", u.getId());
                });
    }

    public void resetPassword(String token, String password) {
        Instant now = clock.now();
        PasswordResetToken reset = resets.findByTokenHash(Tokens.sha256(token == null ? "" : token))
                .filter(r -> r.usable(now))
                .orElseThrow(() -> new ApiException(HttpStatus.GONE, "RESET_LINK_INVALID", "This reset link has expired or was already used. Request a new one."));
        AppUser user = users.findById(reset.getUserId()).orElseThrow(() -> ApiException.notFound("Account"));
        PasswordPolicy.check(password, user.getEmail());
        reset.use(now);
        user.changePassword(passwords.encode(password), now);
        if (user.getEmailVerifiedAt() == null) user.verifyEmail(now); // the link proves the address
        revokeAllSessions(user.getId(), "PASSWORD_RESET");
        audit.record("PASSWORD_RESET", "app_user", user.getId());
    }

    // ---- Invitations and verification ----------------------------------------------------------

    /** Creates a new single-use setup link for an INVITED account; older links stop working. */
    public void sendInvitation(AppUser user, UUID invitedBy) {
        if (user.getStatus() != UserStatus.INVITED) throw ApiException.conflict("ALREADY_ACTIVE", "This account is already set up.");
        Instant now = clock.now();
        invitations.findByUserIdAndConsumedAtIsNullAndRevokedAtIsNull(user.getId()).forEach(i -> i.revoke(now));
        invitations.flush();
        String token = Tokens.newToken();
        Invitation inv = invitations.save(new Invitation(user, Tokens.sha256(token), now.plus(props.accounts().invitationTtl()), invitedBy));
        String template = user.getRole() == Role.GROWTH_PARTNER ? "invitation-growth-partner" : "invitation-employee";
        email.enqueue(new EmailMessage(template, user.getEmail(), Map.of("name", user.getFullName(),
                "link", props.baseUrl() + "/invitation/" + token, "hours", props.accounts().invitationTtl().toHours()),
                "invite:" + inv.getId(), true, "app_user", user.getId()));
        audit.record("INVITATION_SENT", "app_user", user.getId(), null, Map.of("role", user.getRole().name()));
    }

    @Transactional(readOnly = true)
    public InvitationView invitation(String token) {
        Invitation inv = openInvitation(token);
        return new InvitationView(inv.getEmail(), inv.getFullName(), inv.getRole(), inv.getExpiresAt());
    }

    public void acceptInvitation(String token, String password) {
        Invitation inv = openInvitation(token);
        AppUser user = users.findById(inv.getUserId()).orElseThrow(() -> ApiException.notFound("Account"));
        PasswordPolicy.check(password, user.getEmail());
        Instant now = clock.now();
        user.activateFromInvitation(passwords.encode(password), now);
        inv.consume(now);
        directory.evict(user.getId());
        audit.record("INVITATION_ACCEPTED", "app_user", user.getId());
    }

    private Invitation openInvitation(String token) {
        Instant now = clock.now();
        Invitation inv = invitations.findByTokenHash(Tokens.sha256(token == null ? "" : token))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "INVITATION_INVALID", "This setup link is not valid."));
        if (inv.getConsumedAt() != null) throw new ApiException(HttpStatus.GONE, "INVITATION_USED", "This setup link was already used. Sign in instead.");
        if (!inv.open(now)) throw new ApiException(HttpStatus.GONE, "INVITATION_EXPIRED", "This setup link has expired. Ask for a new one.");
        return inv;
    }

    public void sendVerification(AppUser user, Instant now) {
        String token = Tokens.newToken();
        EmailVerificationToken t = verifications.save(new EmailVerificationToken(user.getId(), user.getEmail(), Tokens.sha256(token), now.plus(Duration.ofHours(24))));
        email.enqueue(new EmailMessage("email-verification", user.getEmail(), Map.of("name", user.getFullName(),
                "link", props.baseUrl() + "/verify-email?token=" + token), "verify:" + t.getEmail() + ":" + now.toEpochMilli(),
                true, "app_user", user.getId()));
    }

    public void verifyEmail(String token) {
        Instant now = clock.now();
        EmailVerificationToken t = verifications.findByTokenHash(Tokens.sha256(token == null ? "" : token)).filter(v -> v.usable(now))
                .orElseThrow(() -> new ApiException(HttpStatus.GONE, "VERIFICATION_LINK_INVALID", "This verification link has expired or was already used. Sign in to get a new one."));
        AppUser user = users.findById(t.getUserId()).orElseThrow(() -> ApiException.notFound("Account"));
        if (!user.getEmail().equalsIgnoreCase(t.getEmail())) throw new ApiException(HttpStatus.GONE, "VERIFICATION_LINK_INVALID", "This link is for a different address.");
        t.use(now);
        user.verifyEmail(now);
        directory.evict(user.getId());
        audit.record("EMAIL_VERIFIED", "app_user", user.getId());
    }

    // ---- Development-only tooling ------------------------------------------------------------------

    /**
     * Marks an account's email verified without a token, so local testing is not blocked by a
     * broken SMTP setup. Refused unless {@code APP_ENV=dev}, even if this method is reached by some
     * path other than {@link DevController} (defence in depth, docs/05 §5): the mandatory first-login
     * password change and every other login rule are untouched, since this only does what
     * {@link AppUser#verifyEmail} already does for a proven link.
     */
    public void devVerifyEmail(String rawEmail) {
        if (props.env() != AppProperties.Env.DEV) {
            throw new ApiException(HttpStatus.FORBIDDEN, "DEV_ONLY", "This action is only available when APP_ENV=dev.");
        }
        String emailAddr = normalise(rawEmail);
        AppUser user = users.findByEmailIgnoreCase(emailAddr).orElseThrow(() -> ApiException.notFound("Account"));
        if (user.getEmailVerifiedAt() != null) return; // already verified; nothing to do
        user.verifyEmail(clock.now());
        directory.evict(user.getId());
        audit.record("DEV_EMAIL_VERIFIED", "app_user", user.getId());
    }

    // ---- helpers ---------------------------------------------------------------------------------

    static String normalise(String email) {
        if (email == null || email.isBlank()) throw ApiException.field("email", "Enter your email address.");
        return email.trim().toLowerCase(java.util.Locale.ROOT);
    }

    static String mask(String email) {
        int at = email.indexOf('@');
        if (at <= 1) return "•••" + email.substring(Math.max(at, 0));
        return email.charAt(0) + "•••" + email.substring(at);
    }

    private static ApiException invalidCredentials() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "The email or password is not correct.");
    }

    private static ApiException invalidCode() {
        return new ApiException(HttpStatus.BAD_REQUEST, "OTP_INVALID", "That code is not valid.");
    }

    private static ApiException sessionEnded() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "SESSION_ENDED", "Your session has ended. Sign in again.");
    }
}
