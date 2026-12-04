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

import dev.despical.securepdf.config.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Stores files on the local filesystem, typically a Docker volume shared with
 * nginx so downloads can be served with {@code X-Accel-Redirect}.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Slf4j
@Service
public class LocalStorageService implements StorageService {

    /**
     * Temp files are created owner only, but nginx runs as another user and
     * serves stored files straight from the shared volume, so they must be
     * readable by others once stored.
     */
    private static final Set<PosixFilePermission> STORED_PERMISSIONS = PosixFilePermissions.fromString("rw-r--r--");

    private final Path root;
    private final Path temp;

    public LocalStorageService(AppProperties properties) throws IOException {
        this.root = properties.storage().path().toAbsolutePath().normalize();
        this.temp = root.resolve(".tmp");
        Files.createDirectories(temp);
        cleanStaleTempFiles();
        log.info("Storing files in {}", root);
    }

    @Override
    public Path createTempFile(String suffix) throws IOException {
        return Files.createTempFile(temp, "spdf-", suffix);
    }

    @Override
    public void store(String key, Path source) throws IOException {
        Path target = resolve(key);
        Files.createDirectories(target.getParent());

        if (Files.exists(target)) {
            Files.deleteIfExists(source);
            return;
        }

        if (Files.getFileStore(source).supportsFileAttributeView("posix")) {
            Files.setPosixFilePermissions(source, STORED_PERMISSIONS);
        }

        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(source, target);
        } catch (FileAlreadyExistsException exception) {
            Files.deleteIfExists(source);
        }
    }

    @Override
    public Path resolve(String key) {
        Path path = root.resolve(key).normalize();

        if (!path.startsWith(root)) {
            throw new IllegalArgumentException("Key escapes the storage root: " + key);
        }

        return path;
    }

    @Override
    public boolean exists(String key) {
        return Files.isRegularFile(resolve(key));
    }

    @Override
    public void delete(String key) throws IOException {
        Files.deleteIfExists(resolve(key));
    }

    @Override
    public long usableSpace() {
        try {
            return Files.getFileStore(root).getUsableSpace();
        } catch (IOException exception) {
            return -1;
        }
    }

    @Override
    public long totalSpace() {
        try {
            return Files.getFileStore(root).getTotalSpace();
        } catch (IOException exception) {
            return -1;
        }
    }

    /**
     * Temp files older than a day can only be leftovers from a crash.
     */
    private void cleanStaleTempFiles() {
        Instant limit = Instant.now().minus(Duration.ofDays(1));

        try (Stream<Path> files = Files.list(temp)) {
            files.filter(path -> {
                try {
                    return Files.getLastModifiedTime(path).toInstant().isBefore(limit);
                } catch (IOException exception) {
                    return false;
                }
            }).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // best effort
                }
            });
        } catch (IOException exception) {
            log.warn("Could not clean temp directory {}", temp, exception);
        }
    }
}
