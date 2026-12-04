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

package dev.despical.securepdf.common;

import java.math.BigInteger;
import java.util.UUID;

/**
 * Writes a document id as 22 base62 characters for shorter links
 * ({@code /d/0Kx3…} instead of the 36 character UUID) and reads both forms
 * back, so links shared before keep working.
 *
 * @author Despical
 * <p>
 * Created at 03.12.2026
 */
public final class ShortID {

    private static final String ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
    private static final BigInteger BASE = BigInteger.valueOf(ALPHABET.length());
    private static final int LENGTH = 22;

    private ShortID() {
    }

    public static String encode(UUID id) {
        BigInteger value = new BigInteger(1, toBytes(id));
        char[] out = new char[LENGTH];

        for (int index = LENGTH - 1; index >= 0; index--) {
            BigInteger[] division = value.divideAndRemainder(BASE);
            out[index] = ALPHABET.charAt(division[1].intValue());
            value = division[0];
        }

        return new String(out);
    }

    /**
     * Reads a short id or a regular UUID.
     *
     * @throws IllegalArgumentException when the text is neither
     */
    public static UUID parse(String text) {
        if (text.length() == 36) {
            return UUID.fromString(text);
        }

        if (text.length() != LENGTH) {
            throw new IllegalArgumentException("Not a document id: " + text);
        }

        BigInteger value = BigInteger.ZERO;

        for (int index = 0; index < LENGTH; index++) {
            int digit = ALPHABET.indexOf(text.charAt(index));

            if (digit < 0) {
                throw new IllegalArgumentException("Not a document id: " + text);
            }

            value = value.multiply(BASE).add(BigInteger.valueOf(digit));
        }

        if (value.bitLength() > 128) {
            throw new IllegalArgumentException("Not a document id: " + text);
        }

        long most = value.shiftRight(64).longValue();
        long least = value.longValue();
        return new UUID(most, least);
    }

    private static byte[] toBytes(UUID id) {
        byte[] bytes = new byte[16];
        long most = id.getMostSignificantBits();
        long least = id.getLeastSignificantBits();

        for (int index = 0; index < 8; index++) {
            bytes[index] = (byte) (most >>> (56 - 8 * index));
            bytes[8 + index] = (byte) (least >>> (56 - 8 * index));
        }

        return bytes;
    }
}
