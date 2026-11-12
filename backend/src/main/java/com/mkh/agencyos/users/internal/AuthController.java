package com.mkh.agencyos.users.internal;

import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Public authentication endpoints (docs/05 §6). Rate limited; responses never reveal whether an email exists. */
@RestController
@RequestMapping("/api/v1/auth")
class AuthController {

    record LoginRequest(@NotBlank @Size(max = 254) String email, @NotBlank @Size(max = 200) String password) { }
    record OtpRequest(@NotNull UUID challengeId, @NotBlank @Size(max = 10) String code) { }
    record EmailRequest(@NotBlank @Size(max = 254) String email) { }
    record ResetRequest(@NotBlank @Size(max = 200) String token, @NotBlank @Size(max = 200) String password) { }
    record PasswordRequest(@NotBlank @Size(max = 200) String password) { }
    record TokenRequest(@NotBlank @Size(max = 200) String token) { }

    record LoginResponse(String status, String accessToken, UUID challengeId, String maskedEmail) { }
    record AccessTokenResponse(String accessToken) { }
    record InvitationResponse(String email, String fullName, String role, Instant expiresAt) { }

    private final AuthService auth;
    private final SessionCookies cookies;

    AuthController(AuthService auth, SessionCookies cookies) {
        this.auth = auth;
        this.cookies = cookies;
    }

    @Operation(summary = "Sign in. Public.")
    @PostMapping("/login")
    LoginResponse login(@Valid @RequestBody LoginRequest body, HttpServletRequest req, HttpServletResponse res) {
        AuthService.LoginResult r = auth.login(body.email(), body.password(), context(req, res));
        return switch (r) {
            case AuthService.Authenticated a -> { cookies.setRefresh(res, a.refreshToken()); yield new LoginResponse("AUTHENTICATED", a.accessToken(), null, null); }
            case AuthService.OtpRequired o -> new LoginResponse("OTP_REQUIRED", null, o.challengeId(), o.maskedEmail());
            case AuthService.VerificationRequired v -> new LoginResponse("EMAIL_VERIFICATION_REQUIRED", null, null, v.maskedEmail());
        };
    }

    @Operation(summary = "Complete sign-in with the emailed code. Public.")
    @PostMapping("/otp/verify")
    AccessTokenResponse verifyOtp(@Valid @RequestBody OtpRequest body, HttpServletRequest req, HttpServletResponse res) {
        AuthService.Authenticated a = auth.verifyOtp(body.challengeId(), body.code(), context(req, res));
        cookies.setRefresh(res, a.refreshToken());
        return new AccessTokenResponse(a.accessToken());
    }

    @Operation(summary = "Rotate the refresh cookie and get a new access token.")
    @PostMapping("/refresh")
    AccessTokenResponse refresh(HttpServletRequest req, HttpServletResponse res) {
        cookies.requireSameSite(req);
        try {
            AuthService.Authenticated a = auth.refresh(cookies.refreshToken(req), context(req, res));
            cookies.setRefresh(res, a.refreshToken());
            return new AccessTokenResponse(a.accessToken());
        } catch (RuntimeException e) {
            cookies.clearRefresh(res);
            throw e;
        }
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(HttpServletRequest req, HttpServletResponse res) {
        cookies.requireSameSite(req);
        auth.logout(cookies.refreshToken(req));
        cookies.clearRefresh(res);
    }

    @PostMapping("/password/forgot")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void forgot(@Valid @RequestBody EmailRequest body, HttpServletRequest req) {
        auth.forgotPassword(body.email(), req.getRemoteAddr());
    }

    @PostMapping("/password/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reset(@Valid @RequestBody ResetRequest body) {
        auth.resetPassword(body.token(), body.password());
    }

    @GetMapping("/invitations/{token}")
    InvitationResponse invitation(@PathVariable String token) {
        AuthService.InvitationView v = auth.invitation(token);
        return new InvitationResponse(v.email(), v.fullName(), v.role().name(), v.expiresAt());
    }

    @PostMapping("/invitations/{token}/accept")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void accept(@PathVariable String token, @Valid @RequestBody PasswordRequest body) {
        auth.acceptInvitation(token, body.password());
    }

    @PostMapping("/email/verify")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void verifyEmail(@Valid @RequestBody TokenRequest body) {
        auth.verifyEmail(body.token());
    }

    private AuthService.ClientContext context(HttpServletRequest req, HttpServletResponse res) {
        return new AuthService.ClientContext(req.getRemoteAddr(), req.getHeader("User-Agent"), cookies.deviceId(req, res));
    }
}
