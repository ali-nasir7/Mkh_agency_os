package com.mkh.agencyos.common.security;

import com.mkh.agencyos.common.error.ApiException;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

/** Reads the caller from the security context populated by the JWT filter. */
public final class CurrentUsers {

    public static final String PROFILE_CLAIM = "profile";
    /** True while the account must set a new password; the API then serves only GET /me and POST /me/password. */
    public static final String PASSWORD_CHANGE_CLAIM = "pwc";

    private CurrentUsers() { }

    public static CurrentUser require() {
        return optional().orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Sign in to continue."));
    }

    public static Optional<CurrentUser> optional() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof Jwt jwt)) return Optional.empty();
        return Optional.of(new CurrentUser(UUID.fromString(jwt.getSubject()), jwt.getClaimAsString(PROFILE_CLAIM),
                auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).collect(Collectors.toUnmodifiableSet())));
    }
}
