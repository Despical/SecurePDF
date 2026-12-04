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

import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
class TOTPServiceTest {

    // Without an admin id the service skips replay tracking, so Redis is not needed.
    private final TOTPService totp = new TOTPService(null);

    @Test
    void base32RoundTrips() {
        byte[] data = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);
        String encoded = Base32.encode(data);

        assertThat(encoded).isEqualTo("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ");
        assertThat(Base32.decode(encoded)).isEqualTo(data);
        assertThat(Base32.decode("gezd gnbv gy3t qojq gezd gnbv gy3t qojq")).isEqualTo(data);
    }

    @Test
    void acceptsTheCurrentCode() throws GeneralSecurityException {
        String secret = totp.generateSecret();
        String code = reference(Base32.decode(secret), System.currentTimeMillis() / 1000 / 30);

        assertThat(totp.verify(secret, code, null)).isTrue();
        assertThat(totp.verify(secret, code.substring(0, 3) + " " + code.substring(3), null)).isTrue();
    }

    @Test
    void rejectsWrongOrMalformedCodes() throws GeneralSecurityException {
        String secret = totp.generateSecret();
        String code = reference(Base32.decode(secret), System.currentTimeMillis() / 1000 / 30 + 5);

        assertThat(totp.verify(secret, code, null)).isFalse();
        assertThat(totp.verify(secret, "12345", null)).isFalse();
        assertThat(totp.verify(secret, "abcdef", null)).isFalse();
        assertThat(totp.verify(null, "123456", null)).isFalse();
    }

    @Test
    void buildsAnOtpAuthUri() {
        assertThat(totp.otpAuthUri("ABC", "jane doe"))
            .startsWith("otpauth://totp/SecurePDF%3Ajane%20doe?secret=ABC")
            .contains("issuer=SecurePDF", "digits=6", "period=30");
    }

    /**
     * Independent RFC 6238 implementation to check the service against.
     */
    private static String reference(byte[] key, long step) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA1");
        mac.init(new SecretKeySpec(key, "HmacSHA1"));
        byte[] hash = mac.doFinal(ByteBuffer.allocate(8).putLong(step).array());
        int offset = hash[hash.length - 1] & 0xf;
        int binary = ((hash[offset] & 0x7f) << 24) | ((hash[offset + 1] & 0xff) << 16)
            | ((hash[offset + 2] & 0xff) << 8) | (hash[offset + 3] & 0xff);
        return String.format("%06d", binary % 1_000_000);
    }
}
