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

package dev.despical.securepdf.admin.auth;

import java.util.Locale;

import dev.despical.securepdf.admin.user.AdminRole;
import dev.despical.securepdf.admin.user.AdminUser;

import java.util.UUID;

/**
 * Authenticated admin, stored as the principal of the security context.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
public record AdminPrincipal(UUID id, String username, String displayName, AdminRole role, boolean totpEnabled,
                             boolean mustChangePassword) {

    public static AdminPrincipal of(AdminUser user) {
        return new AdminPrincipal(user.getId(), user.getUsername(), user.getDisplayName(), user.getRole(),
            user.isTotpEnabled(), user.isMustChangePassword());
    }

    public boolean isOwner() {
        return role == AdminRole.OWNER;
    }

    public String initials() {
        String[] parts = displayName.strip().split("\\s+");
        String first = parts[0].isEmpty() ? "?" : parts[0].substring(0, 1);
        String last = parts.length > 1 ? parts[parts.length - 1].substring(0, 1) : "";
        return (first + last).toUpperCase(Locale.ROOT);
    }
}
