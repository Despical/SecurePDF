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

package dev.despical.securepdf.document;

import dev.despical.securepdf.common.Hashing;
import dev.despical.securepdf.config.AppProperties;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/**
 * Stateless HMAC tokens that bind an action to one document for a limited
 * time. They gate file downloads (so a one time or password protected link
 * cannot be bypassed by guessing the file URL) and remember unlocked
 * password protected documents.
 *
 * <p>Format: {@code <expiry epoch seconds>.<base64url HMAC>}.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Service
public class AccessTokenService {

    public enum Purpose {
        FILE,
        UNLOCK
    }

    private final byte[] secret;
    private final Duration fileTtl;

    public AccessTokenService(AppProperties properties) {
        this.secret = properties.security().linkSecret().getBytes(StandardCharsets.UTF_8);
        this.fileTtl = properties.security().fileTokenTtl();
    }

    public String issue(Purpose purpose, UUID documentId) {
        return issue(purpose, documentId, fileTtl);
    }

    public String issue(Purpose purpose, UUID documentId, Duration ttl) {
        long expiry = Instant.now().plus(ttl).getEpochSecond();
        return expiry + "." + sign(purpose, documentId, expiry);
    }

    public boolean verify(Purpose purpose, UUID documentId, String token) {
        if (token == null || token.length() > 200) {
            return false;
        }

        int dot = token.indexOf('.');

        if (dot <= 0) {
            return false;
        }

        long expiry;

        try {
            expiry = Long.parseLong(token.substring(0, dot));
        } catch (NumberFormatException exception) {
            return false;
        }

        if (Instant.now().getEpochSecond() > expiry) {
            return false;
        }

        return Hashing.constantTimeEquals(sign(purpose, documentId, expiry), token.substring(dot + 1));
    }

    public Duration fileTtl() {
        return fileTtl;
    }

    private String sign(Purpose purpose, UUID documentId, long expiry) {
        byte[] mac = Hashing.hmacSha256(secret, purpose.name() + '|' + documentId + '|' + expiry);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(mac);
    }
}
