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

package dev.despical.securepdf.storage;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Persistent store for sanitized PDFs, addressed by a key derived from the
 * sanitized content hash. Implementations must be safe for concurrent use.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
public interface StorageService {

    /**
     * Creates an empty temporary file on the same volume as the store so a
     * later {@link #store} can be an atomic move.
     */
    Path createTempFile(String suffix) throws IOException;

    /**
     * Moves {@code source} into the store under {@code key}. If the key already
     * exists the source is deleted, content addressing makes them identical.
     */
    void store(String key, Path source) throws IOException;

    /**
     * Local path of a stored object. Remote implementations would download to
     * a cache first.
     */
    Path resolve(String key);

    boolean exists(String key);

    void delete(String key) throws IOException;

    /**
     * Free bytes on the volume, -1 when unknown.
     */
    long usableSpace();

    long totalSpace();

    /**
     * Builds the storage key for a content hash, e.g. {@code ab/abcdef….pdf}.
     */
    static String keyFor(String sha256) {
        return sha256.substring(0, 2) + '/' + sha256 + ".pdf";
    }
}
