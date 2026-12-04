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
 * Keeps the rebuilt PDFs and the page edited copies, each under a key made from its content's fingerprint.
 *
 * Because the key depends only on the content, storing the same file twice keeps one copy, and a stored file never
 * changes. Implementations must be safe to use from several requests at once.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
public interface StorageService {

    /**
     * Creates an empty temporary file on the same volume as the store, so a later {@link #store} can be an atomic
     * move instead of a copy.
     *
     * @param suffix the file's ending, e.g. {@code .pdf}
     * @return the new file; the caller deletes it if it is not stored
     * @throws IOException when the file cannot be created
     */
    Path createTempFile(String suffix) throws IOException;

    /**
     * Moves a file into the store. If the key already exists the source is deleted instead: keys come from the
     * content's fingerprint, so both files are the same.
     *
     * @param key    where to keep it, from {@link #keyFor}
     * @param source the file to move; it is gone afterwards
     * @throws IOException when the file cannot be moved
     */
    void store(String key, Path source) throws IOException;

    /**
     * Where a stored file can be read. A remote implementation would download it to a local cache first.
     *
     * @param key the stored file's key
     * @return its local path; it may not exist if the file was deleted
     */
    Path resolve(String key);

    /**
     * Whether a file is stored under a key.
     *
     * @param key the key
     * @return true when the file is there
     */
    boolean exists(String key);

    /**
     * Deletes a stored file. Deleting a key that does not exist does nothing.
     *
     * @param key the key
     * @throws IOException when the file exists but cannot be deleted
     */
    void delete(String key) throws IOException;

    /**
     * How much more can be stored, for the dashboard.
     *
     * @return free bytes on the volume, -1 when unknown
     */
    long usableSpace();

    /**
     * How big the volume is, for the dashboard.
     *
     * @return its size in bytes, -1 when unknown
     */
    long totalSpace();

    /**
     * The key a rebuilt file is stored under: its fingerprint, in a folder named after the first two characters so
     * no single folder grows too large.
     *
     * @param sha256 the file's lower case SHA-256
     * @return e.g. {@code ab/abcdef….pdf}
     */
    static String keyFor(String sha256) {
        return sha256.substring(0, 2) + '/' + sha256 + ".pdf";
    }
}
