package com.mkh.agencyos.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Boots the whole application (all beans, Flyway V1–V14, security chain, scheduler) on a real PostgreSQL database
 * and checks a few end-to-end facts over HTTP. Runs when IT_DB_URL points at an empty database (CI sets it);
 * the full behavioural suite is tools/live (docs/07).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "IT_DB_URL", matches = "jdbc:postgresql:.+")
class ApplicationBootIT {

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv().getOrDefault("IT_DB_USER", "mkh"));
        r.add("spring.datasource.password", () -> System.getenv().getOrDefault("IT_DB_PASSWORD", "mkh_dev_only"));
        r.add("app.jwt.signing-key", () -> Base64.getEncoder().encodeToString("integration-test-key-not-a-secret-0123456789".getBytes()));
        r.add("app.env", () -> "test");
        r.add("app.mail.enabled", () -> "false");
        r.add("app.accounts.executive-account-email", () -> "exec.it@mkh.test");
        r.add("app.accounts.founder-email", () -> "founder.it@mkh.test");
        r.add("app.accounts.founder-name", () -> "Integration Founder");
        r.add("app.accounts.founder-initial-password", () -> "It-" + java.util.UUID.randomUUID() + "-Aa1!");
        r.add("app.files.local-root", () -> System.getProperty("java.io.tmpdir") + "/mkh-it-files");
    }

    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    final HttpClient http = HttpClient.newHttpClient();

    private HttpResponse<String> get(String path) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void bootsMigratesAndProtectsTheApi() throws Exception {
        assertThat(jdbc.sql("SELECT count(*) FROM flyway_schema_history WHERE success").query(Long.class).single()).isEqualTo(14L);
        assertThat(get("/actuator/health").body()).contains("\"UP\"");
        assertThat(get("/api/v1/leads").statusCode()).isEqualTo(401);
        assertThat(get("/api/v1/portal/projects").statusCode()).isEqualTo(401);
        HttpResponse<String> forged = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/me"))
                .header("Authorization", "Bearer eyJhbGciOiJub25lIn0.eyJzdWIiOiJ4In0.").GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(forged.statusCode()).isEqualTo(401);
        // the Executive invitation is created from configuration on first start
        assertThat(jdbc.sql("SELECT count(*) FROM app_user WHERE email = 'exec.it@mkh.test' AND access_level = 'EXECUTIVE'").query(Long.class).single()).isEqualTo(1L);
    }
}
