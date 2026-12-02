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

import dev.despical.securepdf.config.AppProperties;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Path;

/**
 * Chooses the antivirus implementation and exposes its health.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Configuration(proxyBeanMethods = false)
public class ScannerConfig {

    @Bean
    VirusScanner virusScanner(AppProperties properties) {
        if (properties.clamav().enabled()) {
            return new ClamAvScanner(properties.clamav());
        }

        return new VirusScanner() {

            @Override
            public ScanResult scan(Path path) {
                return ScanResult.ok();
            }

            @Override
            public String engine() {
                return null;
            }

            @Override
            public boolean ping() {
                return true;
            }
        };
    }

    @Bean
    HealthIndicator clamavHealthIndicator(VirusScanner scanner, AppProperties properties) {
        return () -> {
            if (!properties.clamav().enabled()) {
                return Health.unknown().withDetail("enabled", false).build();
            }

            return scanner.ping() ? Health.up().build() : Health.down().build();
        };
    }
}
