package com.mkh.agencyos.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

/** Production refuses to start with unsafe configuration; a correct production configuration passes. */
class StartupChecksProdTest {

    private static final String KEY = Base64.getEncoder().encodeToString(new byte[48]);
    private static final String SITE = "https://os.agency.test";

    private static AppProperties props(String baseUrl, List<String> cors, String fileRoot) {
        return new AppProperties(AppProperties.Env.PROD, baseUrl, cors,
                new AppProperties.Jwt(KEY, Duration.ofMinutes(15), Duration.ofDays(14)),
                new AppProperties.Mail(true, "sender@agency.test", "", false, 5),
                new AppProperties.Files("local", fileRoot, 1, 1, 1),
                new AppProperties.Accounts("founder@agency.test", "Founder", null, null, Duration.ofHours(72), Duration.ofMinutes(30), Duration.ofMinutes(10)));
    }

    private static MockEnvironment prodEnv() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("spring.mail.host", "smtp.agency.test").withProperty("spring.mail.username", "sender@agency.test")
                .withProperty("spring.mail.password", "app-password").withProperty("springdoc.api-docs.enabled", "false")
                .withProperty("springdoc.swagger-ui.enabled", "false");
        env.setActiveProfiles("prod");
        return env;
    }

    private static List<String> problems(AppProperties p, MockEnvironment env) {
        return StartupChecks.check(p, env);
    }

    @Test
    void validProductionConfigurationPasses() {
        assertThat(problems(props(SITE, List.of(SITE), "/app/storage"), prodEnv())).isEmpty();
    }

    @Test
    void refusesWildcardLocalhostOrMissingCors() {
        assertThat(problems(props(SITE, List.of("*"), "/app/storage"), prodEnv())).anyMatch(s -> s.contains("APP_CORS_ALLOWED_ORIGINS"));
        assertThat(problems(props(SITE, List.of("http://localhost:5173"), "/app/storage"), prodEnv())).anyMatch(s -> s.contains("APP_CORS_ALLOWED_ORIGINS"));
        assertThat(problems(props(SITE, List.of(), "/app/storage"), prodEnv())).anyMatch(s -> s.contains("APP_CORS_ALLOWED_ORIGINS"));
        assertThat(problems(props(SITE, List.of("https://other.agency.test"), "/app/storage"), prodEnv())).anyMatch(s -> s.contains("origin of APP_BASE_URL"));
    }

    @Test
    void refusesSwaggerMissingProfileAndRelativeStorage() {
        MockEnvironment swagger = prodEnv().withProperty("springdoc.swagger-ui.enabled", "true");
        assertThat(problems(props(SITE, List.of(SITE), "/app/storage"), swagger)).anyMatch(s -> s.contains("Swagger"));

        MockEnvironment noProfile = prodEnv();
        noProfile.setActiveProfiles();
        assertThat(problems(props(SITE, List.of(SITE), "/app/storage"), noProfile)).anyMatch(s -> s.contains("SPRING_PROFILES_ACTIVE"));

        assertThat(problems(props(SITE, List.of(SITE), "./storage"), prodEnv())).anyMatch(s -> s.contains("FILE_STORAGE_LOCAL_ROOT"));
    }

    @Test
    void refusesHttpBaseUrlAndShortJwtKey() {
        assertThat(problems(props("http://os.agency.test", List.of(SITE), "/app/storage"), prodEnv())).anyMatch(s -> s.contains("https://"));
        AppProperties shortKey = new AppProperties(AppProperties.Env.PROD, SITE, List.of(SITE),
                new AppProperties.Jwt(Base64.getEncoder().encodeToString(new byte[16]), Duration.ofMinutes(15), Duration.ofDays(14)),
                props(SITE, List.of(SITE), "/app/storage").mail(), props(SITE, List.of(SITE), "/app/storage").files(),
                props(SITE, List.of(SITE), "/app/storage").accounts());
        assertThat(problems(shortKey, prodEnv())).anyMatch(s -> s.contains("32 bytes"));
    }

    @Test
    void originIsSchemeHostAndPortOnly() {
        assertThat(StartupChecks.origin("https://os.agency.test/app?x=1")).isEqualTo("https://os.agency.test");
        assertThat(StartupChecks.origin("https://os.agency.test:8443/")).isEqualTo("https://os.agency.test:8443");
    }
}
