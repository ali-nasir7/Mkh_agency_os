package com.mkh.agencyos.users.internal;

import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.security.CurrentUser;
import com.mkh.agencyos.common.security.CurrentUsers;
import com.mkh.agencyos.common.security.Perm;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The signed-in person's own account (SELF_SERVICE). */
@RestController
@RequestMapping("/api/v1/me")
@PreAuthorize(Perm.HAS + Perm.SELF_SERVICE + Perm.END)
class MeController {

    record MeResponse(UUID id, String email, String fullName, String profile, String designation, Set<String> permissions, boolean mustChangePassword) { }
    record ProfileUpdate(@NotBlank @Size(max = 120) String fullName, @Size(max = 40) String phone) { }
    record PasswordChange(@NotBlank @Size(max = 200) String currentPassword, @NotBlank @Size(max = 200) String newPassword) { }
    record SessionResponse(UUID id, String userAgent, Instant issuedAt, Instant lastUsedAt, boolean current) { }

    private final AppUserRepository users;
    private final AuthService auth;
    private final SessionCookies cookies;
    private final JdbcClient jdbc;

    MeController(AppUserRepository users, AuthService auth, SessionCookies cookies, JdbcClient jdbc) {
        this.users = users; this.auth = auth; this.cookies = cookies; this.jdbc = jdbc;
    }

    @GetMapping
    MeResponse me() {
        CurrentUser cu = CurrentUsers.require();
        AppUser u = users.findById(cu.id()).orElseThrow(() -> ApiException.notFound("Account"));
        String designation = jdbc.sql("SELECT designation FROM employee_profile WHERE user_id = :id").param("id", u.getId())
                .query(String.class).optional().orElse(null);
        return new MeResponse(u.getId(), u.getEmail(), u.getFullName(), u.profileKey(), designation,
                new TreeSet<>(cu.permissions()), u.isMustChangePassword());
    }

    @PatchMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @org.springframework.transaction.annotation.Transactional
    void update(@Valid @RequestBody ProfileUpdate body) {
        users.findById(CurrentUsers.require().id()).orElseThrow(() -> ApiException.notFound("Account")).rename(body.fullName(), body.phone());
    }

    @PostMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changePassword(@Valid @RequestBody PasswordChange body, HttpServletRequest req) {
        auth.changePassword(CurrentUsers.require().id(), body.currentPassword(), body.newPassword(), cookies.refreshToken(req));
    }

    @GetMapping("/sessions")
    List<SessionResponse> sessions(HttpServletRequest req) {
        return auth.sessions(CurrentUsers.require().id(), cookies.refreshToken(req)).stream()
                .map(s -> new SessionResponse(s.id(), s.userAgent(), s.issuedAt(), s.lastUsedAt(), s.current())).toList();
    }

    @DeleteMapping("/sessions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void revoke(@PathVariable UUID id) {
        auth.revokeSession(CurrentUsers.require().id(), id);
    }
}
