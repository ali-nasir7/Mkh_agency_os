package com.mkh.agencyos.users.internal;

import com.mkh.agencyos.common.persistence.AuditedEntity;
import com.mkh.agencyos.users.AccessLevel;
import com.mkh.agencyos.users.Role;
import com.mkh.agencyos.users.UserStatus;
import com.mkh.agencyos.users.UserSummary;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;

@Entity
@Table(name = "app_user")
public class AppUser extends AuditedEntity {

    @Column(nullable = false, columnDefinition = "citext")
    private String email;
    @Column(name = "password_hash")
    private String passwordHash;
    @Column(name = "full_name", nullable = false)
    private String fullName;
    private String phone;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Role role;
    @Enumerated(EnumType.STRING)
    @Column(name = "access_level")
    private AccessLevel accessLevel;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private UserStatus status;
    @Column(name = "email_verified_at")
    private Instant emailVerifiedAt;
    @Column(name = "must_change_password", nullable = false)
    private boolean mustChangePassword;
    @Column(name = "failed_login_count", nullable = false)
    private int failedLoginCount;
    @Column(name = "locked_until")
    private Instant lockedUntil;
    @Column(name = "last_login_at")
    private Instant lastLoginAt;
    @Column(name = "password_changed_at")
    private Instant passwordChangedAt;
    @Column(name = "permissions_version", nullable = false)
    private int permissionsVersion = 1;
    @Column(name = "deactivated_at")
    private Instant deactivatedAt;
    @Version
    private int version;

    protected AppUser() { }

    public static AppUser invited(String email, String fullName, Role role, AccessLevel level) {
        AppUser u = new AppUser();
        u.email = email.trim().toLowerCase(java.util.Locale.ROOT);
        u.fullName = fullName.trim();
        u.role = role;
        u.accessLevel = role == Role.EMPLOYEE ? (level == null ? AccessLevel.STANDARD : level) : null;
        u.status = UserStatus.INVITED;
        return u;
    }

    public static AppUser founder(String email, String fullName, String passwordHash) {
        AppUser u = invited(email, fullName, Role.FOUNDER, null);
        u.passwordHash = passwordHash;
        u.status = UserStatus.PENDING_VERIFICATION;
        u.mustChangePassword = true;
        u.passwordChangedAt = Instant.now();
        return u;
    }

    public UserSummary summary() {
        return new UserSummary(getId(), email, fullName, role, accessLevel, status);
    }

    public String profileKey() { return summary().profileKey(); }

    /** Invitation accepted: the email is proven by the link, the password is set, the account is active. */
    public void activateFromInvitation(String passwordHash, Instant now) {
        if (status != UserStatus.INVITED) throw new IllegalStateException("Account is not awaiting setup");
        this.passwordHash = passwordHash;
        this.passwordChangedAt = now;
        this.emailVerifiedAt = now;
        this.status = UserStatus.ACTIVE;
    }

    public void verifyEmail(Instant now) {
        this.emailVerifiedAt = now;
        if (status == UserStatus.PENDING_VERIFICATION) status = UserStatus.ACTIVE;
    }

    public void changePassword(String hash, Instant now) {
        this.passwordHash = hash;
        this.passwordChangedAt = now;
        this.mustChangePassword = false;
        this.failedLoginCount = 0;
        this.lockedUntil = null;
    }

    /**
     * Break-glass reset by the server operator (FounderPasswordRecovery): the temporary password must be replaced at
     * the next sign-in, the lockout is cleared, and every issued access token stops working (permissions_version).
     */
    public void resetPasswordByOperator(String hash, Instant now) {
        this.passwordHash = hash;
        this.passwordChangedAt = now;
        this.mustChangePassword = true;
        this.failedLoginCount = 0;
        this.lockedUntil = null;
        bumpPermissions();
    }

    public void recordFailedLogin(Instant now, int maxAttempts, java.time.Duration lockFor) {
        failedLoginCount++;
        if (failedLoginCount >= maxAttempts) {
            lockedUntil = now.plus(lockFor);
            failedLoginCount = 0;
        }
    }

    public void recordSuccessfulLogin(Instant now) {
        failedLoginCount = 0;
        lockedUntil = null;
        lastLoginAt = now;
    }

    public boolean isLocked(Instant now) { return lockedUntil != null && lockedUntil.isAfter(now); }

    public void suspend() { status = UserStatus.SUSPENDED; bumpPermissions(); }

    public void reactivate() {
        if (status != UserStatus.SUSPENDED) throw new IllegalStateException("Only suspended accounts can be reactivated");
        status = emailVerifiedAt == null ? UserStatus.INVITED : UserStatus.ACTIVE;
        bumpPermissions();
    }

    public void setAccessLevel(AccessLevel level) {
        if (role != Role.EMPLOYEE) throw new IllegalStateException("Only employees have an access level");
        accessLevel = level;
        bumpPermissions();
    }

    public void rename(String fullName, String phone) {
        this.fullName = fullName.trim();
        this.phone = phone == null || phone.isBlank() ? null : phone.trim();
    }

    public void bumpPermissions() { permissionsVersion++; }

    public String getEmail() { return email; }
    public String getPasswordHash() { return passwordHash; }
    public String getFullName() { return fullName; }
    public String getPhone() { return phone; }
    public Role getRole() { return role; }
    public AccessLevel getAccessLevel() { return accessLevel; }
    public UserStatus getStatus() { return status; }
    public Instant getEmailVerifiedAt() { return emailVerifiedAt; }
    public boolean isMustChangePassword() { return mustChangePassword; }
    public Instant getLastLoginAt() { return lastLoginAt; }
    public int getPermissionsVersion() { return permissionsVersion; }
}
