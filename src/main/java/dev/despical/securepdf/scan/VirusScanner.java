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
 * An antivirus engine that every upload is scanned with before it is rebuilt.
 *
 * The default implementation talks to ClamAV over its socket; when scanning is turned off a scanner that finds
 * nothing is used instead, and {@link #engine()} returns {@code null} so reports do not claim a scan happened.
 * Implementations must be safe to call from several uploads at once.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
public interface VirusScanner {

    /**
     * Scans a file.
     *
     * @param path the uploaded file, as it arrived
     * @return whether it is clean and, if not, what was found
     * @throws ScannerUnavailableException when the engine cannot be reached or does not answer in time; the upload
     *                                     is then refused, unless the configuration allows going on without a scan
     */
    ScanResult scan(Path path);

    /**
     * The engine's short name, stored with each file's report.
     *
     * @return e.g. {@code ClamAV}, or {@code null} when scanning is turned off
     */
    String engine();

    /**
     * Whether the engine answers right now. Used by the health check and the admin dashboard; it never throws.
     *
     * @return true when the engine is reachable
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
