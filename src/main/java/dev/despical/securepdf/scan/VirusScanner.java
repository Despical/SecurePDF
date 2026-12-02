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

package dev.despical.securepdf.scan;

import java.nio.file.Path;

/**
 * Antivirus engine abstraction.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
public interface VirusScanner {

    /**
     * Scans the file at {@code path}.
     *
     * @throws ScannerUnavailableException when the engine cannot be reached
     */
    ScanResult scan(Path path);

    /**
     * Short engine name stored with the report, {@code null} when disabled.
     */
    String engine();

    /**
     * Whether the engine is reachable right now. Used by health checks.
     */
    boolean ping();

    /**
     * @param clean     true when nothing was found
     * @param signature name of the detected signature, if any
     */
    record ScanResult(boolean clean, String signature) {

        public static ScanResult ok() {
            return new ScanResult(true, null);
        }
    }

    class ScannerUnavailableException extends RuntimeException {

        public ScannerUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
