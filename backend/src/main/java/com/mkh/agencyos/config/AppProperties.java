package com.mkh.agencyos.config;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** All application settings come from the environment (docs/03 §4.3). Nothing secret has a default. */
@ConfigurationProperties(prefix = "app")
public record AppProperties(
        Env env,
        String baseUrl,
        List<String> corsAllowedOrigins,
        Jwt jwt,
        Mail mail,
        Files files,
        Accounts accounts) {

    public enum Env { DEV, TEST, PROD }

    public record Jwt(String signingKey, Duration accessTtl, Duration refreshTtl) { }

    public record Mail(boolean enabled, String from, String replyTo, boolean captureSecrets, int maxAttempts) { }

    public record Files(String driver, String localRoot, long defaultMaxBytes, long deliverableMaxBytes, long proofMaxBytes) { }

    public record Accounts(String founderEmail, String founderName, String founderInitialPassword, String executiveAccountEmail,
                           Duration invitationTtl, Duration passwordResetTtl, Duration otpTtl) { }

    public boolean isProd() { return env == Env.PROD; }
}
