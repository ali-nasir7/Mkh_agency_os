package com.mkh.agencyos.users.internal;

import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Local-testing helpers that stand in for things normal infrastructure would otherwise do
 * (docs/05 §5), starting with email verification when SMTP is not configured. The whole class is
 * absent from the application context unless {@code APP_ENV=dev} — not just unauthenticated, it
 * does not exist as a bean, so there is nothing to call in test or production.
 */
@RestController
@RequestMapping("/api/v1/dev")
@ConditionalOnProperty(prefix = "app", name = "env", havingValue = "dev")
class DevController {

    record EmailRequest(@NotBlank @Size(max = 254) String email) { }

    private final AuthService auth;

    DevController(AuthService auth) {
        this.auth = auth;
    }

    @Operation(summary = "Dev only: verify an account's email without sending one. Disabled unless APP_ENV=dev.")
    @PostMapping("/verify-email")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void verifyEmail(@Valid @RequestBody EmailRequest body) {
        auth.devVerifyEmail(body.email());
    }
}
