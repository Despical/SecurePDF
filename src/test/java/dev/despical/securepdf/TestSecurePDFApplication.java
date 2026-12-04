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

package dev.despical.securepdf;

import dev.despical.securepdf.support.TestInfrastructure;
import org.springframework.boot.SpringApplication;

import java.nio.file.Path;

/**
 * Runs the full application locally against embedded PostgreSQL and an
 * in-memory Redis. Start it with {@code ./gradlew bootTestRun}. The database
 * and the stored files are kept in {@code data/dev}; delete it to start over.
 *
 * <p>A bootstrap owner {@code admin} with the password
 * {@code change-me-please-now} is created on the first start.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
public final class TestSecurePDFApplication {

    private TestSecurePDFApplication() {
    }

    static void main(String[] args) {
        // Uploads survive restarts: the data lives in data/dev (ignored by git).
        TestInfrastructure.start(Path.of("data", "dev").toAbsolutePath());
        System.setProperty("SECUREPDF_ADMIN_USERNAME", "admin");
        System.setProperty("SECUREPDF_ADMIN_PASSWORD", "change-me-please-now");
        System.setProperty("spring.thymeleaf.cache", "false");
        SpringApplication.run(SecurePDFApplication.class, args);
    }
}
