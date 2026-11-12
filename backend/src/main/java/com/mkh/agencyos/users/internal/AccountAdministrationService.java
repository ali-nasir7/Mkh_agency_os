package com.mkh.agencyos.users.internal;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.users.AccessLevel;
import com.mkh.agencyos.users.AccountAdministration;
import com.mkh.agencyos.users.Role;
import com.mkh.agencyos.users.UserStatus;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Account lifecycle. Callers (employees, growthpartners modules) check the caller's permission;
 * this service re-checks the invariants that must hold whoever calls it.
 */
@Service
@Transactional
class AccountAdministrationService implements AccountAdministration {

    private final AppUserRepository users;
    private final AuthService auth;
    private final AuditTrail audit;
    private final UserDirectoryService directory;
    private final org.springframework.jdbc.core.simple.JdbcClient jdbc;

    AccountAdministrationService(AppUserRepository users, AuthService auth, AuditTrail audit, UserDirectoryService directory,
                                 org.springframework.jdbc.core.simple.JdbcClient jdbc) {
        this.users = users; this.auth = auth; this.audit = audit; this.directory = directory; this.jdbc = jdbc;
    }

    @Override
    public UUID invite(NewAccount account, UUID invitedBy) {
        if (account.role() == Role.FOUNDER) throw ApiException.forbidden();
        String email = AuthService.normalise(account.email());
        if (users.existsByEmailIgnoreCase(email)) throw ApiException.field("email", "An account with this email already exists.");
        AppUser user = users.save(AppUser.invited(email, account.fullName(), account.role(), account.accessLevel()));
        auth.sendInvitation(user, invitedBy);
        audit.record("ACCOUNT_CREATED", "app_user", user.getId(), null,
                Map.of("role", account.role().name(), "accessLevel", String.valueOf(user.getAccessLevel())));
        return user.getId();
    }

    @Override
    public void reinvite(UUID userId, UUID actor) {
        auth.sendInvitation(load(userId), actor);
    }

    @Override
    public void suspend(UUID userId, UUID actor, String reason) {
        AppUser user = load(userId);
        if (user.getRole() == Role.FOUNDER) throw ApiException.forbidden();
        if (user.getId().equals(actor)) throw ApiException.invalid("SELF_SUSPEND", "You cannot suspend your own account.");
        if (user.getStatus() == UserStatus.SUSPENDED) return;
        user.suspend();
        auth.revokeAllSessions(userId, "SUSPENDED");
        audit.record("ACCOUNT_SUSPENDED", "app_user", userId, null, reason == null ? Map.of() : Map.of("reason", reason));
    }

    @Override
    public void reactivate(UUID userId, UUID actor) {
        AppUser user = load(userId);
        try {
            user.reactivate();
        } catch (IllegalStateException e) {
            throw ApiException.invalid("NOT_SUSPENDED", "Only suspended accounts can be reactivated.");
        }
        directory.evict(userId);
        audit.record("ACCOUNT_REACTIVATED", "app_user", userId);
    }

    @Override
    public void changeAccessLevel(UUID userId, AccessLevel level, UUID actor) {
        AppUser user = load(userId);
        if (user.getRole() != Role.EMPLOYEE) throw ApiException.invalid("NOT_EMPLOYEE", "Only employees have an access level.");
        AccessLevel before = user.getAccessLevel();
        if (before == level) return;
        user.setAccessLevel(level);
        directory.evict(userId);
        audit.record("ACCESS_LEVEL_CHANGED", "app_user", userId, Map.of("accessLevel", before.name()), Map.of("accessLevel", level.name()));
    }

    @Override
    public void updateName(UUID userId, String fullName, String phone) {
        load(userId).rename(fullName, phone);
    }

    @Override
    public void setGrants(UUID userId, java.util.Set<String> codes, UUID actor) {
        AppUser user = load(userId);
        if (user.getRole() != Role.EMPLOYEE) throw ApiException.invalid("NOT_EMPLOYEE", "Individual permissions apply to employees only.");
        java.util.List<String> allowed = jdbc.sql("SELECT code FROM permission WHERE permission_group = 'E' AND NOT founder_only").query(String.class).list();
        for (String c : codes) {
            if (!allowed.contains(c)) throw ApiException.field("permissions", "Permission " + c + " cannot be granted individually.");
        }
        java.util.List<String> before = jdbc.sql("SELECT permission_code FROM user_permission_grant WHERE user_id = :u ORDER BY 1").param("u", userId).query(String.class).list();
        jdbc.sql("DELETE FROM user_permission_grant WHERE user_id = :u").param("u", userId).update();
        for (String c : codes) {
            jdbc.sql("INSERT INTO user_permission_grant (user_id, permission_code, granted_by) VALUES (:u, :c, :by)").param("u", userId).param("c", c).param("by", actor).update();
        }
        user.bumpPermissions();
        directory.evict(userId);
        audit.record("PERMISSION_GRANTS_CHANGED", "app_user", userId, Map.of("grants", before), Map.of("grants", new java.util.TreeSet<>(codes)));
    }

    private AppUser load(UUID id) {
        return users.findById(id).orElseThrow(() -> ApiException.notFound("Account"));
    }
}
