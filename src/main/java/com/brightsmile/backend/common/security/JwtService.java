package com.brightsmile.backend.common.security;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;

import javax.crypto.SecretKey;

import com.brightsmile.backend.common.config.AppProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

@Component
public class JwtService {

    public static final String TYPE_PATIENT = "patient";
    public static final String TYPE_STAFF = "staff";

    public record IssuedToken(String token, Instant expiresAt) {
    }

    private final SecretKey key;
    private final long ttlMinutes;
    private final Clock clock;

    public JwtService(AppProperties properties, Clock clock) {
        String secret = properties.jwt() == null ? null : properties.jwt().secret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("app.jwt.secret must be set and at least 32 characters long");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.ttlMinutes = properties.jwt().ttlMinutes() > 0 ? properties.jwt().ttlMinutes() : 10080;
        this.clock = clock;
    }

    public IssuedToken issuePatientToken(UUID accountId) {
        Instant now = clock.instant();
        Instant expiresAt = now.plus(ttlMinutes, ChronoUnit.MINUTES);
        String token = Jwts.builder()
                .subject(accountId.toString())
                .claim("type", TYPE_PATIENT)
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .signWith(key)
                .compact();
        return new IssuedToken(token, expiresAt);
    }

    public IssuedToken issueStaffToken(UUID staffUserId, UUID organizationId, String role, UUID doctorId) {
        Instant now = clock.instant();
        Instant expiresAt = now.plus(ttlMinutes, ChronoUnit.MINUTES);
        JwtBuilder builder = Jwts.builder()
                .subject(staffUserId.toString())
                .claim("type", TYPE_STAFF)
                .claim("org", organizationId.toString())
                .claim("role", role)
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt));
        if (doctorId != null) {
            builder.claim("doctorId", doctorId.toString());
        }
        return new IssuedToken(builder.signWith(key).compact(), expiresAt);
    }

    /** Returns the patient account id if the token is a valid, unexpired patient token. */
    public Optional<UUID> parsePatientToken(String token) {
        return parseClaims(token)
                .filter(c -> TYPE_PATIENT.equals(c.get("type", String.class)))
                .map(c -> UUID.fromString(c.getSubject()));
    }

    /** Returns the staff principal if the token is a valid, unexpired staff token. */
    public Optional<StaffPrincipal> parseStaffToken(String token) {
        return parseClaims(token)
                .filter(c -> TYPE_STAFF.equals(c.get("type", String.class)))
                .flatMap(c -> {
                    try {
                        UUID staffUserId = UUID.fromString(c.getSubject());
                        String orgStr = c.get("org", String.class);
                        String role = c.get("role", String.class);
                        if (orgStr == null || role == null || role.isBlank()) {
                            return Optional.empty();
                        }
                        UUID orgId = UUID.fromString(orgStr);
                        String doctorIdStr = c.get("doctorId", String.class);
                        UUID doctorId = doctorIdStr == null || doctorIdStr.isBlank() ? null : UUID.fromString(doctorIdStr);
                        return Optional.of(new StaffPrincipal(staffUserId, orgId, role, doctorId));
                    } catch (IllegalArgumentException e) {
                        return Optional.empty();
                    }
                });
    }

    private Optional<Claims> parseClaims(String token) {
        try {
            Claims claims = Jwts.parser().verifyWith(key).clock(() -> Date.from(clock.instant())).build()
                    .parseSignedClaims(token).getPayload();
            return Optional.of(claims);
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
