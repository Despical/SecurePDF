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

package dev.despical.securepdf.admin.user;

import dev.despical.securepdf.config.AppProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Creates the first owner account from {@code SECUREPDF_SECURITY_BOOTSTRAP_*}
 * on an empty database. Does nothing once any admin exists.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AdminBootstrap implements ApplicationRunner {

    private final AdminUserService adminUsers;
    private final AdminUserRepository admins;
    private final AppProperties properties;

    @Override
    public void run(ApplicationArguments args) {
        AppProperties.Security security = properties.security();

        if (adminUsers.bootstrap(security.bootstrapUsername(), security.bootstrapPassword())) {
            log.info("Created owner account '{}' from configuration", security.bootstrapUsername());
        } else if (admins.count() == 0) {
            log.warn("No admin account exists. Set securepdf.security.bootstrap-username and "
                + "bootstrap-password to create the first owner.");
        }
    }
}
