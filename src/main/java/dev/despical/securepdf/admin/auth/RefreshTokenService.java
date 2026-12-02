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

package dev.despical.securepdf.admin.auth;

import dev.despical.securepdf.common.Hashing;
import dev.despical.securepdf.config.AppProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Opaque, rotating refresh tokens kept in Redis. Only a hash of each token is
 * stored. Every use returns a fresh token and invalidates the old one, so a
 * stolen token is useless once the real owner refreshes.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Service
@RequiredArgsConstructor
public class RefreshTokenService {

    private static final String TOKEN_PREFIX = "rt:";
    private static final String USER_PREFIX = "rt:user:";
    private static final Duration ROTATION_GRACE = Duration.ofSeconds(20);

    private final StringRedisTemplate redis;
    private final AppProperties properties;

    public String issue(UUID adminId) {
        String token = Hashing.randomToken(32);
        String hash = Hashing.sha256Hex(token);
        Duration ttl = properties.security().refreshTokenTtl();

        redis.opsForValue().set(TOKEN_PREFIX + hash, adminId.toString(), ttl);
        redis.opsForSet().add(USER_PREFIX + adminId, hash);
        redis.expire(USER_PREFIX + adminId, ttl);
        return token;
    }

    /**
     * Consumes {@code token} and, if it was valid, returns its owner together
     * with a replacement token.
     */
    public Optional<Rotation> rotate(String token) {
        if (token == null || token.isBlank() || token.length() > 100) {
            return Optional.empty();
        }

        String hash = Hashing.sha256Hex(token);
        String owner = redis.opsForValue().get(TOKEN_PREFIX + hash);

        if (owner == null) {
            return Optional.empty();
        }

        // The old token survives a few seconds so parallel requests that carry it
        // (e.g. several tabs refreshing at once) do not sign the admin out.
        redis.expire(TOKEN_PREFIX + hash, ROTATION_GRACE);
        UUID adminId = UUID.fromString(owner);
        return Optional.of(new Rotation(adminId, issue(adminId)));
    }

    public void revoke(String token) {
        if (token == null || token.isBlank()) {
            return;
        }

        String hash = Hashing.sha256Hex(token);
        String owner = redis.opsForValue().getAndDelete(TOKEN_PREFIX + hash);

        if (owner != null) {
            redis.opsForSet().remove(USER_PREFIX + owner, hash);
        }
    }

    /**
     * Signs an admin out everywhere, e.g. after a password change.
     */
    public void revokeAll(UUID adminId) {
        Set<String> hashes = redis.opsForSet().members(USER_PREFIX + adminId);

        if (hashes != null) {
            hashes.forEach(hash -> redis.delete(TOKEN_PREFIX + hash));
        }

        redis.delete(USER_PREFIX + adminId);
    }

    public record Rotation(UUID adminId, String token) {
    }
}
