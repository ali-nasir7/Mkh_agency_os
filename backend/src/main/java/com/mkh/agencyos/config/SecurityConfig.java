package com.mkh.agencyos.config;

import com.mkh.agencyos.common.security.CurrentUsers;
import com.mkh.agencyos.users.UserDirectory;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * Stateless API security (docs/01 §5, docs/05 §4): Bearer JWT; authorities are loaded from the
 * database for every request (cached ≤ 60 s, evicted on change) so revoked access applies at once.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    public static final String[] PUBLIC = {
            "/api/v1/auth/login", "/api/v1/auth/otp/verify", "/api/v1/auth/refresh", "/api/v1/auth/logout",
            "/api/v1/auth/password/forgot", "/api/v1/auth/password/reset", "/api/v1/auth/invitations/**",
            "/api/v1/auth/email/verify", "/actuator/health", "/actuator/health/**"};

    @Bean
    SecurityFilterChain api(HttpSecurity http, AppProperties props, UserDirectory directory) throws Exception {
        http.csrf(c -> c.disable()) // Bearer tokens; the two cookie endpoints check header + Origin (SessionCookies)
            .cors(c -> c.configurationSource(cors(props)))
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .headers(h -> h
                .contentSecurityPolicy(csp -> csp.policyDirectives("default-src 'none'; frame-ancestors 'none'"))
                .referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER))
                .frameOptions(f -> f.deny()))
            .authorizeHttpRequests(a -> {
                a.requestMatchers(PUBLIC).permitAll();
                if (!props.isProd()) a.requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll();
                // DevController itself only exists when APP_ENV=dev; this just lets the Founder reach it before signing in.
                if (!props.isProd()) a.requestMatchers("/api/v1/dev/**").permitAll();
                a.requestMatchers(HttpMethod.OPTIONS, "/**").permitAll();
                a.anyRequest().authenticated();
            })
            .oauth2ResourceServer(o -> o
                .jwt(j -> j.jwtAuthenticationConverter(new PermissionLoadingConverter(directory)))
                .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
            .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
            .addFilterAfter(new PasswordChangeGate(), org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter.class);
        return http.build();
    }

    @Bean
    JwtDecoder jwtDecoder(AppProperties props) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(JwtKeys.signingKey(props))
                .macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(JwtKeys.ISSUER));
        return decoder;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new DelegatingPasswordEncoder("bcrypt", Map.of("bcrypt", new BCryptPasswordEncoder(12)));
    }

    private static CorsConfigurationSource cors(AppProperties props) {
        CorsConfiguration c = new CorsConfiguration();
        c.setAllowedOrigins(props.corsAllowedOrigins() == null ? List.of() : props.corsAllowedOrigins());
        c.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE"));
        c.setAllowedHeaders(List.of("Authorization", "Content-Type", "X-Requested-With"));
        c.setExposedHeaders(List.of("Content-Disposition", "X-Request-Id"));
        c.setAllowCredentials(true);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", c);
        return source;
    }

    /** Turns a valid JWT into an authentication whose authorities are the user's current permissions. */
    static final class PermissionLoadingConverter implements Converter<Jwt, AbstractAuthenticationToken> {
        private final UserDirectory directory;

        PermissionLoadingConverter(UserDirectory directory) { this.directory = directory; }

        @Override
        public AbstractAuthenticationToken convert(Jwt jwt) {
            UUID userId = UUID.fromString(jwt.getSubject());
            Set<String> permissions = directory.permissionsOf(userId);
            if (permissions.isEmpty()) throw new InvalidBearerTokenException("Session ended");
            if (jwt.getClaimAsString(CurrentUsers.PROFILE_CLAIM) == null) throw new InvalidBearerTokenException("Malformed token");
            return new JwtAuthenticationToken(jwt, permissions.stream().map(SimpleGrantedAuthority::new).toList(), userId.toString());
        }
    }
}
