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

import java.util.Locale;

import dev.despical.securepdf.admin.AdminException;
import dev.despical.securepdf.admin.auth.AdminPrincipal;
import dev.despical.securepdf.admin.auth.token.RefreshTokenService;
import dev.despical.securepdf.admin.auth.totp.TOTPService;
import dev.despical.securepdf.audit.AuditAction;
import dev.despical.securepdf.audit.AuditService;
import dev.despical.securepdf.common.Hashing;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Account management for administrators: creation by owners, password and
 * two factor changes by the admins themselves.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Service
@RequiredArgsConstructor
public class AdminUserService {

    public static final int MIN_PASSWORD_LENGTH = 12;

    private final AdminUserRepository admins;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenService refreshTokens;
    private final TOTPService totp;
    private final AuditService audit;

    /**
     * Creates an admin with a random temporary password that must be changed
     * on first sign in.
     *
     * @return the temporary password, shown once to the creating owner
     */
    @Transactional
    public String create(String username, String displayName, AdminRole role, AdminPrincipal actor) {
        String normalized = username.strip();

        if (!normalized.matches("[A-Za-z0-9._-]{3,64}")) {
            throw new AdminException("admin.error.username-format");
        }

        if (admins.existsByUsernameIgnoreCase(normalized)) {
            throw new AdminException("admin.error.username-taken");
        }

        String temporary = Hashing.randomToken(12);
        AdminUser user = new AdminUser();
        user.setUsername(normalized);
        user.setDisplayName(displayName == null || displayName.isBlank() ? normalized : displayName.strip());
        user.setRole(role);
        user.setPasswordHash(passwordEncoder.encode(temporary));
        user.setMustChangePassword(true);
        user.setCreatedAt(Instant.now());
        admins.save(user);

        audit.record(actor.username(), AuditAction.ADMIN_CREATED, normalized, "role " + role);
        return temporary;
    }

    /**
     * Creates the first owner from configuration if the table is empty.
     */
    @Transactional
    public boolean bootstrap(String username, String password) {
        if (admins.count() > 0 || username == null || username.isBlank() || password == null || password.isBlank()) {
            return false;
        }

        AdminUser user = new AdminUser();
        user.setUsername(username.strip());
        user.setDisplayName(username.strip());
        user.setRole(AdminRole.OWNER);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setMustChangePassword(password.length() < MIN_PASSWORD_LENGTH);
        user.setCreatedAt(Instant.now());
        admins.save(user);
        return true;
    }

    @Transactional
    public void setEnabled(UUID id, boolean enabled, AdminPrincipal actor) {
        AdminUser user = require(id);
        guardSelf(user, actor);
        guardLastOwner(user, enabled ? user.getRole() : null);
        user.setEnabled(enabled);

        if (!enabled) {
            refreshTokens.revokeAll(id);
        }

        audit.record(actor.username(), AuditAction.ADMIN_UPDATED, user.getUsername(), enabled ? "enabled" : "disabled");
    }

    @Transactional
    public void setRole(UUID id, AdminRole role, AdminPrincipal actor) {
        AdminUser user = require(id);
        guardSelf(user, actor);
        guardLastOwner(user, role);
        user.setRole(role);
        audit.record(actor.username(), AuditAction.ADMIN_UPDATED, user.getUsername(), "role " + role);
    }

    @Transactional
    public void delete(UUID id, AdminPrincipal actor) {
        AdminUser user = require(id);
        guardSelf(user, actor);
        guardLastOwner(user, null);
        refreshTokens.revokeAll(id);
        admins.delete(user);
        audit.record(actor.username(), AuditAction.ADMIN_DELETED, user.getUsername(), null);
    }

    @Transactional
    public void resetSecondFactor(UUID id, AdminPrincipal actor) {
        AdminUser user = require(id);
        user.setTotpEnabled(false);
        user.setTotpSecret(null);
        refreshTokens.revokeAll(id);
        audit.record(actor.username(), AuditAction.TOTP_RESET, user.getUsername(), null);
    }

    /**
     * The name other admins see in the sidebar, the admins list and the audit log.
     */
    @Transactional
    public void changeDisplayName(AdminPrincipal actor, String displayName) {
        String name = displayName == null ? "" : displayName.strip();

        if (name.isEmpty() || name.length() > 100) {
            throw new AdminException("admin.error.display-name");
        }

        AdminUser user = require(actor.id());

        if (name.equals(user.getDisplayName())) {
            return;
        }

        user.setDisplayName(name);
        audit.record(actor.username(), AuditAction.ADMIN_UPDATED, user.getUsername(), "display name");
    }

    @Transactional
    public void changePassword(AdminPrincipal actor, String current, String next) {
        AdminUser user = require(actor.id());

        if (!passwordEncoder.matches(current == null ? "" : current, user.getPasswordHash())) {
            throw new AdminException("admin.error.wrong-password");
        }

        validatePassword(next, user.getUsername());

        if (passwordEncoder.matches(next, user.getPasswordHash())) {
            throw new AdminException("admin.error.same-password");
        }

        user.setPasswordHash(passwordEncoder.encode(next));
        user.setMustChangePassword(false);
        refreshTokens.revokeAll(user.getId());
        audit.record(actor.username(), AuditAction.PASSWORD_CHANGED, null, null);
    }

    /**
     * Stores a fresh, not yet active secret and returns it for enrollment.
     */
    @Transactional
    public String beginTotpSetup(AdminPrincipal actor) {
        AdminUser user = require(actor.id());

        if (user.isTotpEnabled()) {
            throw new AdminException("admin.error.totp-already-enabled");
        }

        String secret = totp.generateSecret();
        user.setTotpSecret(secret);
        return secret;
    }

    @Transactional
    public void enableTotp(AdminPrincipal actor, String code) {
        AdminUser user = require(actor.id());

        if (user.getTotpSecret() == null || !totp.verify(user.getTotpSecret(), code, user.getId())) {
            throw new AdminException("admin.error.totp-invalid");
        }

        user.setTotpEnabled(true);
        audit.record(actor.username(), AuditAction.TOTP_ENABLED, null, null);
    }

    @Transactional
    public void disableTotp(AdminPrincipal actor, String code) {
        AdminUser user = require(actor.id());

        if (!user.isTotpEnabled() || !totp.verify(user.getTotpSecret(), code, user.getId())) {
            throw new AdminException("admin.error.totp-invalid");
        }

        user.setTotpEnabled(false);
        user.setTotpSecret(null);
        audit.record(actor.username(), AuditAction.TOTP_DISABLED, null, null);
    }

    public AdminUser require(UUID id) {
        return admins.findById(id).orElseThrow(() -> new AdminException("admin.error.not-found"));
    }

    public static void validatePassword(String password, String username) {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH || password.length() > 128) {
            throw new AdminException("admin.error.password-length");
        }

        if (password.toLowerCase(Locale.ROOT).contains(username.toLowerCase(Locale.ROOT))) {
            throw new AdminException("admin.error.password-username");
        }
    }

    private static void guardSelf(AdminUser user, AdminPrincipal actor) {
        if (user.getId().equals(actor.id())) {
            throw new AdminException("admin.error.self");
        }
    }

    /**
     * Prevents removing the last enabled owner, which would lock everybody out
     * of admin management.
     */
    private void guardLastOwner(AdminUser user, AdminRole newRole) {
        if (user.getRole() == AdminRole.OWNER && user.isEnabled() && newRole != AdminRole.OWNER
            && admins.countByRoleAndEnabledTrue(AdminRole.OWNER) <= 1) {
            throw new AdminException("admin.error.last-owner");
        }
    }
}
