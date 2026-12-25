package com.supermarket.platform.auth.config;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.supermarket.platform.auth.application.AuthProperties;
import com.supermarket.platform.auth.domain.AuthSessionRepository;
import com.supermarket.platform.common.web.CurrentUser;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/** Every endpoint needs a token unless it is listed here. Controllers then ask for a specific permission. */
@Configuration
@EnableMethodSecurity
class SecurityConfig {

    @ConfigurationProperties("app.cors")
    record CorsSettings(@DefaultValue List<String> allowedOrigins) {
    }

    private static final String[] PUBLIC_AUTH = {
        "/api/v1/auth/register", "/api/v1/auth/request-otp", "/api/v1/auth/verify-otp", "/api/v1/auth/login",
        "/api/v1/auth/refresh", "/api/v1/auth/password/forgot", "/api/v1/auth/password/reset"
    };

    /** Browsing the shop needs no account. */
    private static final String[] PUBLIC_SHOP = {
        "/api/v1/home", "/api/v1/store", "/api/v1/categories", "/api/v1/brands", "/api/v1/products", "/api/v1/products/**",
        "/media/**"
    };

    @Bean
    SecurityFilterChain api(HttpSecurity http, ProblemAuthenticationEntryPoint entryPoint) throws Exception {
        return http
                .csrf(AbstractHttpConfigurer::disable) // No cookies: the token travels in a header.
                .cors(cors -> { })
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.POST, PUBLIC_AUTH).permitAll()
                        // Driving licences and photos of doors. Staff read them through the API.
                        .requestMatchers("/media/private/**").denyAll()
                        .requestMatchers(HttpMethod.GET, PUBLIC_SHOP).permitAll()
                        // Browsers cannot send a header with a WebSocket, so the token is its first message.
                        .requestMatchers(HttpMethod.GET, "/api/v1/live/**").permitAll()
                        // Proves itself with a signature instead.
                        .requestMatchers(HttpMethod.POST, "/api/v1/payments/webhook").permitAll()
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        // Served on the management port only, which must not be exposed to the internet.
                        .requestMatchers(EndpointRequest.toAnyEndpoint()).permitAll()
                        .requestMatchers("/error").permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(server -> server
                        .authenticationEntryPoint(entryPoint)
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(authorities())))
                .exceptionHandling(errors -> errors.authenticationEntryPoint(entryPoint))
                .build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    JwtEncoder jwtEncoder(AuthProperties properties) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(key(properties)));
    }

    @Bean
    JwtDecoder jwtDecoder(AuthProperties properties, AuthSessionRepository sessions, Clock clock) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key(properties)).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(properties.jwt().issuer()), liveSession(sessions, clock)));
        return decoder;
    }

    /** One indexed lookup per request buys an instant effect for logout, deactivation and role changes. */
    private static OAuth2TokenValidator<Jwt> liveSession(AuthSessionRepository sessions, Clock clock) {
        var ended = OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "The session has ended", null));
        return jwt -> {
            String id = jwt.getClaimAsString(CurrentUser.SESSION_CLAIM);
            return id != null && sessions.isUsable(UUID.fromString(id), clock.instant())
                    ? OAuth2TokenValidatorResult.success() : ended;
        };
    }

    private static JwtAuthenticationConverter authorities() {
        var permissions = new JwtGrantedAuthoritiesConverter();
        permissions.setAuthoritiesClaimName("permissions");
        permissions.setAuthorityPrefix("");
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(permissions);
        return converter;
    }

    private static SecretKey key(AuthProperties properties) {
        return new SecretKeySpec(properties.jwt().secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(CorsSettings settings) {
        var cors = new CorsConfiguration();
        cors.setAllowedOrigins(settings.allowedOrigins());
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key", "X-Request-Id"));
        cors.setExposedHeaders(List.of("X-Request-Id", "Retry-After"));
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", cors);
        return source;
    }
}
