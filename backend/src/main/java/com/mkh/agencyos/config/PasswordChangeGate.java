package com.mkh.agencyos.config;

import com.mkh.agencyos.common.security.CurrentUsers;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Server-side enforcement of "must change password" (Founder bootstrap, docs/05 §5): while the access token carries
 * the flag, every API call except reading /me and changing the password answers 403 PASSWORD_CHANGE_REQUIRED.
 * After the change the client refreshes its token, which no longer carries the flag.
 */
final class PasswordChangeGate extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken t && Boolean.TRUE.equals(t.getToken().getClaimAsBoolean(CurrentUsers.PASSWORD_CHANGE_CLAIM))
                && !allowed(req)) {
            res.setStatus(HttpServletResponse.SC_FORBIDDEN);
            res.setContentType("application/problem+json");
            res.getWriter().write("{\"type\":\"about:blank\",\"title\":\"Password change required\",\"status\":403,"
                    + "\"code\":\"PASSWORD_CHANGE_REQUIRED\",\"detail\":\"Set a new password before using the app.\"}");
            return;
        }
        chain.doFilter(req, res);
    }

    private static boolean allowed(HttpServletRequest req) {
        String path = req.getRequestURI();
        String m = req.getMethod();
        return path.startsWith("/api/v1/auth/") || ("GET".equals(m) && "/api/v1/me".equals(path)) || ("POST".equals(m) && "/api/v1/me/password".equals(path))
                || ("GET".equals(m) && "/api/v1/me/notifications".equals(path));
    }
}
