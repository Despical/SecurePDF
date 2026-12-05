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

import dev.despical.securepdf.common.Hashing;
import dev.despical.securepdf.config.AppProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Opaque, rotating refresh tokens kept in the database, so admins stay signed in across restarts. Only a
 * hash of each token is stored. Every use returns a fresh token and invalidates the old one, so a stolen
 * token is useless once the real owner refreshes.
 * <p>
 * A remembered device keeps its token for the configured lifetime (30 days by default); otherwise the token
 * lasts {@link #SESSION_TTL} and its cookie ends with the browser session.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Service
@RequiredArgsConstructor
public class RefreshTokenService {

    /**
     * How long a token from a device that was not remembered stays valid.
     */
    public static final Duration SESSION_TTL = Duration.ofHours(12);
    private static final Duration ROTATION_GRACE = Duration.ofSeconds(20);

    private final JdbcTemplate jdbc;
    private final AppProperties properties;

    @Transactional
    public String issue(UUID adminId, boolean remember) {
        String token = Hashing.randomToken(32);
        Instant now = Instant.now();
        Duration ttl = remember ? properties.security().refreshTokenTtl() : SESSION_TTL;

        jdbc.update("DELETE FROM admin_refresh_token WHERE expires_at < ?", Timestamp.from(now));
        jdbc.update("""
            INSERT INTO admin_refresh_token (token_hash, admin_id, remember, expires_at, created_at)
            VALUES (?, ?, ?, ?, ?)""",
            Hashing.sha256Hex(token), adminId, remember, Timestamp.from(now.plus(ttl)), Timestamp.from(now));
        return token;
    }

    /**
     * Consumes {@code token} and, if it was valid, returns its owner together
     * with a replacement token.
     */
    @Transactional
    public Optional<Rotation> rotate(String token) {
        if (token == null || token.isBlank() || token.length() > 100) {
            return Optional.empty();
        }

        String hash = Hashing.sha256Hex(token);
        Timestamp now = Timestamp.from(Instant.now());
        List<Rotation> found = jdbc.query(
            "SELECT admin_id, remember FROM admin_refresh_token WHERE token_hash = ? AND expires_at > ?",
            (row, _) -> new Rotation(row.getObject("admin_id", UUID.class), null, row.getBoolean("remember")),
            hash, now);

        if (found.isEmpty()) {
            return Optional.empty();
        }

        // The old token survives a few seconds so parallel requests that carry it
        // (e.g. several tabs refreshing at once) do not sign the admin out.
        jdbc.update("UPDATE admin_refresh_token SET expires_at = LEAST(expires_at, ?) WHERE token_hash = ?",
            Timestamp.from(Instant.now().plus(ROTATION_GRACE)), hash);
        Rotation owner = found.getFirst();
        return Optional.of(new Rotation(owner.adminId(), issue(owner.adminId(), owner.remember()), owner.remember()));
    }

    /**
     * @return whether {@code token} belongs to a remembered device
     */
    public boolean isRemembered(String token) {
        if (token == null || token.isBlank()) {
            return false;
        }

        return jdbc.queryForList("SELECT remember FROM admin_refresh_token WHERE token_hash = ?",
            Boolean.class, Hashing.sha256Hex(token)).contains(true);
    }

    public void revoke(String token) {
        if (token == null || token.isBlank()) {
            return;
        }

        jdbc.update("DELETE FROM admin_refresh_token WHERE token_hash = ?", Hashing.sha256Hex(token));
    }

    /**
     * Signs an admin out everywhere, e.g. after a password change.
     */
    public void revokeAll(UUID adminId) {
        jdbc.update("DELETE FROM admin_refresh_token WHERE admin_id = ?", adminId);
    }

    public record Rotation(UUID adminId, String token, boolean remember) {
    }
}
