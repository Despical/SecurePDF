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

import dev.despical.securepdf.admin.auth.totp.TOTPService;
import dev.despical.securepdf.admin.user.AdminUser;
import dev.despical.securepdf.admin.user.AdminUserRepository;
import dev.despical.securepdf.audit.AuditAction;
import dev.despical.securepdf.audit.AuditService;
import dev.despical.securepdf.common.Hashing;
import dev.despical.securepdf.config.AppProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Password and second factor verification for the admin panel.
 *
 * <p>Failed attempts are counted per account and lock it for a while after
 * the configured maximum. Unknown usernames still pay for a password hash so
 * response times do not reveal which accounts exist.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Service
@RequiredArgsConstructor
public class LoginService {

    private static final Duration PENDING_TTL = Duration.ofMinutes(5);
    private static final String PENDING_PREFIX = "2fa:pending:";

    private final AdminUserRepository admins;
    private final PasswordEncoder passwordEncoder;
    private final TOTPService totp;
    private final StringRedisTemplate redis;
    private final AuditService audit;
    private final AppProperties properties;

    private volatile String dummyHash;

    @Transactional(noRollbackFor = RuntimeException.class)
    public Outcome authenticate(String username, String password) {
        Instant now = Instant.now();
        Optional<AdminUser> found = username == null ? Optional.empty() : admins.findByUsername(username.strip());

        if (found.isEmpty()) {
            passwordEncoder.matches(password == null ? "" : password, dummyHash());
            audit.record(username, AuditAction.LOGIN_FAILED, null, "unknown user");
            return Outcome.failed();
        }

        AdminUser user = found.get();

        if (!user.isEnabled()) {
            passwordEncoder.matches(password == null ? "" : password, dummyHash());
            audit.record(user.getUsername(), AuditAction.LOGIN_FAILED, null, "account disabled");
            return Outcome.failed();
        }

        if (user.isLocked(now)) {
            audit.record(user.getUsername(), AuditAction.LOGIN_LOCKED, null, "attempt while locked");
            return Outcome.locked(user.getLockedUntil());
        }

        if (password == null || !passwordEncoder.matches(password, user.getPasswordHash())) {
            int attempts = user.getFailedAttempts() + 1;
            user.setFailedAttempts(attempts);

            if (attempts >= properties.security().maxFailedLogins()) {
                user.setLockedUntil(now.plus(properties.security().lockDuration()));
                user.setFailedAttempts(0);
                audit.record(user.getUsername(), AuditAction.LOGIN_LOCKED, null, attempts + " failed attempts");
                return Outcome.locked(user.getLockedUntil());
            }

            audit.record(user.getUsername(), AuditAction.LOGIN_FAILED, null, "wrong password");
            return Outcome.failed();
        }

        user.setFailedAttempts(0);
        user.setLockedUntil(null);

        if (user.isTotpEnabled()) {
            String pending = Hashing.randomToken(32);
            redis.opsForValue().set(PENDING_PREFIX + Hashing.sha256Hex(pending), user.getId().toString(), PENDING_TTL);
            return new Outcome(Status.TOTP_REQUIRED, user, pending, null);
        }

        return success(user, now);
    }

    @Transactional(noRollbackFor = RuntimeException.class)
    public Outcome verifySecondFactor(String pendingToken, String code) {
        if (pendingToken == null || pendingToken.isBlank()) {
            return Outcome.expired();
        }

        String key = PENDING_PREFIX + Hashing.sha256Hex(pendingToken);
        String adminId = redis.opsForValue().get(key);

        if (adminId == null) {
            return Outcome.expired();
        }

        Instant now = Instant.now();
        AdminUser user = admins.findById(UUID.fromString(adminId)).orElse(null);

        if (user == null || !user.isEnabled() || user.isLocked(now)) {
            redis.delete(key);
            return Outcome.expired();
        }

        if (!totp.verify(user.getTotpSecret(), code, user.getId())) {
            int attempts = user.getFailedAttempts() + 1;
            user.setFailedAttempts(attempts);

            if (attempts >= properties.security().maxFailedLogins()) {
                user.setLockedUntil(now.plus(properties.security().lockDuration()));
                user.setFailedAttempts(0);
                redis.delete(key);
                audit.record(user.getUsername(), AuditAction.LOGIN_LOCKED, null, "too many wrong 2FA codes");
                return Outcome.locked(user.getLockedUntil());
            }

            audit.record(user.getUsername(), AuditAction.LOGIN_FAILED, null, "wrong 2FA code");
            return new Outcome(Status.FAILED, user, pendingToken, null);
        }

        redis.delete(key);
        user.setFailedAttempts(0);
        return success(user, now);
    }

    private Outcome success(AdminUser user, Instant now) {
        user.setLastLoginAt(now);
        audit.record(user.getUsername(), AuditAction.LOGIN_SUCCESS, null, null);
        return new Outcome(Status.SUCCESS, user, null, null);
    }

    private String dummyHash() {
        String local = dummyHash;

        if (local == null) {
            local = passwordEncoder.encode(Hashing.randomToken(16));
            dummyHash = local;
        }

        return local;
    }

    public static Duration pendingTtl() {
        return PENDING_TTL;
    }

    public enum Status {
        SUCCESS,
        TOTP_REQUIRED,
        FAILED,
        LOCKED,
        EXPIRED
    }

    /**
     * @param user          the admin, set on success and 2FA challenge
     * @param pendingToken  set when a second factor is required
     * @param lockedUntil   set when the account is locked
     */
    public record Outcome(Status status, AdminUser user, String pendingToken, Instant lockedUntil) {

        static Outcome failed() {
            return new Outcome(Status.FAILED, null, null, null);
        }

        static Outcome locked(Instant until) {
            return new Outcome(Status.LOCKED, null, null, until);
        }

        static Outcome expired() {
            return new Outcome(Status.EXPIRED, null, null, null);
        }
    }
}
