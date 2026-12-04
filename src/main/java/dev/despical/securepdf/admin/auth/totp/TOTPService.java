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

package dev.despical.securepdf.admin.auth.totp;

import dev.despical.securepdf.common.Hashing;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

/**
 * RFC 6238 time based one time passwords (SHA-1, 6 digits, 30 seconds), the
 * flavor every authenticator app understands. Accepts one step of clock drift
 * and refuses to accept the same code twice.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Service
@RequiredArgsConstructor
public class TOTPService {

    private static final int DIGITS = 6;
    private static final int PERIOD_SECONDS = 30;
    private static final int SECRET_BYTES = 20;
    private static final String ISSUER = "SecurePDF";

    private final StringRedisTemplate redis;
    private final Clock clock = Clock.systemUTC();

    public String generateSecret() {
        return Base32.encode(Hashing.randomBytes(SECRET_BYTES));
    }

    public String otpAuthUri(String secret, String username) {
        String label = URLEncoder.encode(ISSUER + ':' + username, StandardCharsets.UTF_8).replace("+", "%20");
        return "otpauth://totp/" + label + "?secret=" + secret + "&issuer=" + ISSUER
            + "&algorithm=SHA1&digits=" + DIGITS + "&period=" + PERIOD_SECONDS;
    }

    /**
     * Verifies {@code code} for {@code secret}. A successfully used time step is
     * remembered per admin so a sniffed code cannot be replayed.
     */
    public boolean verify(String secret, String code, UUID adminId) {
        if (secret == null || code == null) {
            return false;
        }

        String digits = code.replaceAll("\\s", "");

        if (!digits.matches("\\d{" + DIGITS + "}")) {
            return false;
        }

        byte[] key = Base32.decode(secret);
        long currentStep = clock.millis() / 1000 / PERIOD_SECONDS;

        for (long step = currentStep - 1; step <= currentStep + 1; step++) {
            if (Hashing.constantTimeEquals(generate(key, step), digits)) {
                return markUsed(adminId, step);
            }
        }

        return false;
    }

    private boolean markUsed(UUID adminId, long step) {
        if (adminId == null) {
            return true;
        }

        Boolean first = redis.opsForValue().setIfAbsent("totp:used:" + adminId + ':' + step, "1",
            Duration.ofSeconds(PERIOD_SECONDS * 4L));
        return Boolean.TRUE.equals(first);
    }

    static String generate(byte[] key, long step) {
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key, "HmacSHA1"));
            byte[] hash = mac.doFinal(ByteBuffer.allocate(8).putLong(step).array());
            int offset = hash[hash.length - 1] & 0x0f;
            int binary = ((hash[offset] & 0x7f) << 24)
                | ((hash[offset + 1] & 0xff) << 16)
                | ((hash[offset + 2] & 0xff) << 8)
                | (hash[offset + 3] & 0xff);
            int otp = binary % (int) Math.pow(10, DIGITS);
            return String.format("%0" + DIGITS + "d", otp);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("HmacSHA1 is not available", exception);
        }
    }
}
