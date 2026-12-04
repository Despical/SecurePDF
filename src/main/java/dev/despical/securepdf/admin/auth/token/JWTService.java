/*
 * SecurePDF - Safe PDF viewing with content disarm and reconstruction.
 * Copyright (C) 2026  Berke Akçen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package dev.despical.securepdf.admin.auth.token;

import dev.despical.securepdf.admin.user.AdminUser;
import dev.despical.securepdf.config.AppProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;

/**
 * Issues and validates short lived HS256 access tokens for the admin panel.
 * The token only identifies the admin, authorization data is reloaded from
 * the database on every request so disabling an account takes effect at once.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Service
public class JWTService {

    private static final String ISSUER = "securepdf";
    private static final String AUDIENCE = "securepdf-admin";

    private final SecretKey key;
    private final Duration ttl;

    public JWTService(AppProperties properties) {
        this.key = Keys.hmacShaKeyFor(sha256(properties.security().jwtSecret()));
        this.ttl = properties.security().accessTokenTtl();
    }

    public String issue(AdminUser user) {
        Instant now = Instant.now();
        return Jwts.builder()
            .issuer(ISSUER)
            .audience().add(AUDIENCE).and()
            .subject(user.getId().toString())
            .claim("usr", user.getUsername())
            .id(UUID.randomUUID().toString())
            .issuedAt(Date.from(now))
            .expiration(Date.from(now.plus(ttl)))
            .signWith(key, Jwts.SIG.HS256)
            .compact();
    }

    /**
     * @return the admin id when the token is valid and unexpired
     */
    public Optional<UUID> verify(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }

        try {
            Claims claims = Jwts.parser()
                .verifyWith(key)
                .requireIssuer(ISSUER)
                .requireAudience(AUDIENCE)
                .clockSkewSeconds(5)
                .build()
                .parseSignedClaims(token)
                .getPayload();
            return Optional.of(UUID.fromString(claims.getSubject()));
        } catch (JwtException | IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    public Duration ttl() {
        return ttl;
    }

    /**
     * Derives a fixed 256 bit key so operators can use any sufficiently random
     * secret string without worrying about its exact length.
     */
    private static byte[] sha256(String secret) {
        if (secret.length() < 32) {
            throw new IllegalStateException("securepdf.security.jwt-secret must be at least 32 characters");
        }

        try {
            return MessageDigest.getInstance("SHA-256").digest(secret.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
