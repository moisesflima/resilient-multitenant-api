package com.example.apigateway.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.ReactiveAuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.Date;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Reactive JWT authentication filter for Spring Cloud Gateway.
 * Validates JWT and extracts tenant_id and roles.
 */
@Component
public class JwtAuthenticationFilter implements ReactiveAuthenticationManager {

    private final Algorithm algorithm;

    public JwtAuthenticationFilter(@org.springframework.beans.factory.annotation.Value("${jwt.secret:demo-secret}") String secret) {
        this.algorithm = Algorithm.HMAC256(secret);
    }

    @Override
    public Mono<Authentication> authenticate(Authentication authentication) {
        if (authentication == null || authentication.getCredentials() == null) {
            return Mono.empty();
        }

        String token = authentication.getCredentials().toString();
        
        try {
            DecodedJWT jwt = JWT.require(algorithm).build().verify(token);

            // Check expiration
            if (jwt.getExpiresAt().before(new Date())) {
                return Mono.error(new JWTVerificationException("Token expired"));
            }

            // Extract subject (user ID)
            String subject = jwt.getSubject();
            if (subject == null || subject.isBlank()) {
                return Mono.error(new JWTVerificationException("Missing subject"));
            }

            // Extract tenant_id claim
            String tenantId = jwt.getClaim("tenant_id").asString();
            if (tenantId == null || tenantId.isBlank()) {
                return Mono.error(new JWTVerificationException("Missing tenant_id claim"));
            }

            // Extract roles claim
            List<String> roles = jwt.getClaim("roles").asList(String.class);
            if (roles == null || roles.isEmpty()) {
                roles = List.of("TENANT_READER"); // Default role
            }

            List<SimpleGrantedAuthority> authorities = roles.stream()
                .map(role -> new SimpleGrantedAuthority("ROLE_" + role))
                .collect(Collectors.toList());

            // Create authentication with tenant_id in details
            var auth = new UsernamePasswordAuthenticationToken(subject, token, authorities);
            auth.setDetails(Map.of("tenant_id", tenantId, "roles", roles));

            return Mono.just(auth);

        } catch (JWTVerificationException e) {
            return Mono.error(e);
        }
    }

    /**
     * Generates a demo JWT token for testing.
     */
    public static String generateDemoToken(String subject, String tenantId, List<String> roles) {
        Algorithm algorithm = Algorithm.HMAC256("demo-secret");
        return JWT.create()
            .withSubject(subject)
            .withClaim("tenant_id", tenantId)
            .withClaim("roles", roles)
            .withIssuedAt(new Date())
            .withExpiresAt(new Date(System.currentTimeMillis() + 3600000)) // 1 hour
            .sign(algorithm);
    }
}