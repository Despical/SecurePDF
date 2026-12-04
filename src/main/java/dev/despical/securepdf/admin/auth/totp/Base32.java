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

import lombok.experimental.UtilityClass;

import java.io.ByteArrayOutputStream;
import java.util.Locale;

/**
 * RFC 4648 Base32 without padding, the encoding authenticator apps expect for
 * TOTP secrets.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@UtilityClass
public class Base32 {

    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

    public String encode(byte[] data) {
        StringBuilder result = new StringBuilder((data.length * 8 + 4) / 5);
        int buffer = 0;
        int bits = 0;

        for (byte value : data) {
            buffer = (buffer << 8) | (value & 0xff);
            bits += 8;

            while (bits >= 5) {
                result.append(ALPHABET.charAt((buffer >> (bits - 5)) & 31));
                bits -= 5;
            }
        }

        if (bits > 0) {
            result.append(ALPHABET.charAt((buffer << (5 - bits)) & 31));
        }

        return result.toString();
    }

    public byte[] decode(String encoded) {
        String normalized = encoded.replace("=", "").replace(" ", "").toUpperCase(Locale.ROOT);
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        int buffer = 0;
        int bits = 0;

        for (char character : normalized.toCharArray()) {
            int value = ALPHABET.indexOf(character);

            if (value < 0) {
                throw new IllegalArgumentException("Invalid Base32 character: " + character);
            }

            buffer = (buffer << 5) | value;
            bits += 5;

            if (bits >= 8) {
                result.write((buffer >> (bits - 8)) & 0xff);
                bits -= 8;
            }
        }

        return result.toByteArray();
    }
}
