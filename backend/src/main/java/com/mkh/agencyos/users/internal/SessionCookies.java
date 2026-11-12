package com.mkh.agencyos.users.internal;

import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.security.Tokens;
import com.mkh.agencyos.config.AppProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.Arrays;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * Refresh token transport: HttpOnly, Secure, SameSite=Strict cookie limited to /api/v1.
 * Cookie-authenticated endpoints also require the X-Requested-With header and an allowed Origin (CSRF, docs/01 §5).
 */
@Component
public class SessionCookies {

    static final String REFRESH = "mkh_rt";
    static final String DEVICE = "mkh_dev";
    static final String CSRF_HEADER = "X-Requested-With";
    static final String CSRF_VALUE = "mkh-agency-os";

    private final AppProperties props;

    SessionCookies(AppProperties props) { this.props = props; }

    void setRefresh(HttpServletResponse res, String token) {
        res.addHeader(HttpHeaders.SET_COOKIE, cookie(REFRESH, token, "/api/v1", props.jwt().refreshTtl()).toString());
    }

    void clearRefresh(HttpServletResponse res) {
        res.addHeader(HttpHeaders.SET_COOKIE, cookie(REFRESH, "", "/api/v1", Duration.ZERO).toString());
    }

    /** Long-lived random device id used for new-device OTP (P-14). Holds no account data. */
    String deviceId(HttpServletRequest req, HttpServletResponse res) {
        String existing = read(req, DEVICE);
        if (existing != null && existing.length() >= 32) return existing;
        String id = Tokens.newToken();
        res.addHeader(HttpHeaders.SET_COOKIE, cookie(DEVICE, id, "/api/v1/auth", Duration.ofDays(365)).toString());
        return null; // a device seen for the first time is unknown
    }

    String refreshToken(HttpServletRequest req) { return read(req, REFRESH); }

    void requireSameSite(HttpServletRequest req) {
        if (!CSRF_VALUE.equals(req.getHeader(CSRF_HEADER))) throw csrf();
        String origin = req.getHeader(HttpHeaders.ORIGIN);
        if (origin != null && props.corsAllowedOrigins() != null && !props.corsAllowedOrigins().contains(origin)) {
            String self = props.baseUrl();
            // exact origin match: a prefix test would accept https://os.example.co for https://os.example.com
            if (self == null || !com.mkh.agencyos.config.StartupChecks.origin(self).equals(origin)) throw csrf();
        }
    }

    private ResponseCookie cookie(String name, String value, String path, Duration maxAge) {
        return ResponseCookie.from(name, value).httpOnly(true).secure(props.isProd() || (props.baseUrl() != null && props.baseUrl().startsWith("https")))
                .sameSite("Strict").path(path).maxAge(maxAge).build();
    }

    private static String read(HttpServletRequest req, String name) {
        Cookie[] cookies = req.getCookies();
        if (cookies == null) return null;
        return Arrays.stream(cookies).filter(c -> name.equals(c.getName())).map(Cookie::getValue).findFirst().orElse(null);
    }

    private static ApiException csrf() {
        return new ApiException(HttpStatus.FORBIDDEN, "CSRF_REJECTED", "This request was rejected for security reasons. Reload the page.");
    }
}
