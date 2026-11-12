package com.mkh.agencyos.flow;

import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Real PostgreSQL for the flow tests: a dedicated database given by IT_FLOW_DB_URL is cleaned and migrated with the
 * production Flyway scripts (V1–V12) before each test class. Spring's real JdbcClient is used; nothing is emulated.
 */
final class FlowDatabase {

    private FlowDatabase() { }

    static JdbcClient fresh() {
        DriverManagerDataSource ds = new DriverManagerDataSource(System.getenv("IT_FLOW_DB_URL"),
                System.getenv().getOrDefault("IT_DB_USER", "mkh"), System.getenv().getOrDefault("IT_DB_PASSWORD", "mkh_dev_only"));
        migrate(ds);
        return JdbcClient.create(ds);
    }

    private static void migrate(DataSource ds) {
        Flyway f = Flyway.configure().dataSource(ds).locations("classpath:db/migration").cleanDisabled(false).load();
        f.clean();
        f.migrate();
    }

    /** A real Spring Security Jwt carrying the claims the application reads (subject and profile). */
    static Jwt jwt(UUID user, String profile) {
        return Jwt.withTokenValue(Base64.getEncoder().encodeToString(user.toString().getBytes())).header("alg", "HS256")
                .subject(user.toString()).claims(c -> c.putAll(Map.of("profile", profile))).build();
    }
}
