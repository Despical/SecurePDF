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

package dev.despical.securepdf.support;

import com.github.fppt.jedismock.RedisServer;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

/**
 * Starts an embedded PostgreSQL and an in-memory Redis once per JVM, so tests
 * and the local dev runner need neither Docker nor installed services.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
public final class TestInfrastructure {

    private static EmbeddedPostgres postgres;
    private static RedisServer redis;
    private static Path storage;

    private TestInfrastructure() {
    }

    /**
     * Starts throwaway services: a fresh database and storage folder every time.
     */
    public static synchronized void start() {
        start(null);
    }

    /**
     * Starts the services, keeping the database and the stored files in
     * {@code dataDirectory} across restarts when it is given.
     *
     * @param dataDirectory where to keep data between runs, or {@code null} for throwaway data
     */
    public static synchronized void start(Path dataDirectory) {
        if (postgres != null) {
            return;
        }

        try {
            EmbeddedPostgres.Builder builder = EmbeddedPostgres.builder()
                // initdb rejects non-ASCII system locale names such as Turkish_Türkiye.1254.
                .setLocaleConfig("locale", "C")
                .setLocaleConfig("lc-messages", "C");

            if (dataDirectory != null) {
                Path database = Files.createDirectories(dataDirectory.resolve("postgres"));
                stopLeftover(database);
                builder.setDataDirectory(database).setCleanDataDirectory(false);
            }

            postgres = builder.start();

            try (Connection connection = postgres.getPostgresDatabase().getConnection();
                 Statement statement = connection.createStatement();
                 ResultSet existing = statement.executeQuery("SELECT 1 FROM pg_database WHERE datname = 'securepdf'")) {
                if (!existing.next()) {
                    statement.execute("CREATE DATABASE securepdf");
                }
            }

            redis = RedisServer.newRedisServer().start();
            storage = dataDirectory != null
                ? Files.createDirectories(dataDirectory.resolve("files"))
                : Files.createTempDirectory("securepdf-files");
        } catch (Exception exception) {
            throw new IllegalStateException("Could not start test infrastructure", exception);
        }

        System.setProperty("SECUREPDF_DB_URL", postgres.getJdbcUrl("postgres", "securepdf"));
        System.setProperty("SECUREPDF_DB_USER", "postgres");
        System.setProperty("SECUREPDF_DB_PASSWORD", "postgres");
        System.setProperty("SECUREPDF_REDIS_HOST", redis.getHost());
        System.setProperty("SECUREPDF_REDIS_PORT", String.valueOf(redis.getBindPort()));
        System.setProperty("SECUREPDF_STORAGE_PATH", storage.toString());
        setDefault("SECUREPDF_JWT_SECRET", "test-jwt-secret-that-is-long-enough-0123456789");
        setDefault("SECUREPDF_LINK_SECRET", "test-link-secret-that-is-long-enough-0123456789");
        setDefault("SECUREPDF_SECURE_COOKIES", "false");
        setDefault("SECUREPDF_CLAMAV_ENABLED", "false");

        Runtime.getRuntime().addShutdownHook(new Thread(TestInfrastructure::stop));
    }

    /**
     * A run that was killed outright (no shutdown hooks) leaves its postgres
     * running on the data directory, which would block the next start.
     */
    private static void stopLeftover(Path database) throws IOException {
        Path pidFile = database.resolve("postmaster.pid");

        if (!Files.exists(pidFile)) {
            return;
        }

        // The file also holds the data path in the system code page: read it as bytes.
        String firstLine = Files.readAllLines(pidFile, StandardCharsets.ISO_8859_1).stream().findFirst().orElse("").trim();

        try {
            // The pid may have been reused since: only stop it if it is still a postgres.
            ProcessHandle.of(Long.parseLong(firstLine))
                .filter(handle -> handle.info().command().map(command -> command.toLowerCase().contains("postgres")).orElse(false))
                .ifPresent(postmaster -> {
                postmaster.descendants().forEach(ProcessHandle::destroyForcibly);
                postmaster.destroyForcibly();
                postmaster.onExit().join();
            });
        } catch (NumberFormatException ignored) {
            // Not a pid file we understand: let postgres report it.
            return;
        }

        Files.deleteIfExists(pidFile);
    }

    public static Path storage() {
        return storage;
    }

    private static void setDefault(String key, String value) {
        if (System.getProperty(key) == null && System.getenv(key) == null) {
            System.setProperty(key, value);
        }
    }

    private static void stop() {
        try {
            if (redis != null) {
                redis.stop();
            }

            if (postgres != null) {
                postgres.close();
            }
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
