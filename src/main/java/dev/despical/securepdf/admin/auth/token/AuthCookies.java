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

package dev.despical.securepdf.admin.auth.token;

import dev.despical.securepdf.config.AppProperties;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Writes the admin session cookies. Access and refresh tokens never reach
 * JavaScript ({@code HttpOnly}) and are only sent to the admin paths
 * ({@code SameSite=Strict}).
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Component
@RequiredArgsConstructor
public class AuthCookies {

    public static final String ACCESS = "spdf_at";
    public static final String REFRESH = "spdf_rt";
    public static final String PENDING_2FA = "spdf_2fa";
    /**
     * Carries the "remember this device" choice across the 2FA step.
     */
    public static final String PENDING_REMEMBER = "spdf_2fa_rm";
    public static final String CSRF = "spdf_csrf";

    /**
     * A negative max age leaves Max-Age out, so the cookie lasts until the browser closes.
     */
    private static final Duration SESSION = Duration.ofSeconds(-1);

    private final AppProperties properties;

    /**
     * Writes both tokens. A remembered device keeps the refresh cookie for its whole lifetime; otherwise it is
     * a session cookie that the browser drops when it closes.
     */
    public void writeSession(HttpServletResponse response, String accessToken, String refreshToken, boolean remember) {
        add(response, ACCESS, accessToken, "/admin", properties.security().accessTokenTtl());
        add(response, REFRESH, refreshToken, "/admin", remember ? properties.security().refreshTokenTtl() : SESSION);
    }

    /**
     * Drops the CSRF token so the first page after signing in gets a fresh one.
     */
    public void clearCsrf(HttpServletResponse response) {
        add(response, CSRF, "", "/", Duration.ZERO);
    }

    public void writeAccess(HttpServletResponse response, String accessToken) {
        add(response, ACCESS, accessToken, "/admin", properties.security().accessTokenTtl());
    }

    public void writePending(HttpServletResponse response, String token, Duration ttl, boolean remember) {
        add(response, PENDING_2FA, token, "/admin/login", ttl);
        add(response, PENDING_REMEMBER, remember ? "1" : "", "/admin/login", remember ? ttl : Duration.ZERO);
    }

    public void clearPending(HttpServletResponse response) {
        add(response, PENDING_2FA, "", "/admin/login", Duration.ZERO);
        add(response, PENDING_REMEMBER, "", "/admin/login", Duration.ZERO);
    }

    public void clearSession(HttpServletResponse response) {
        add(response, ACCESS, "", "/admin", Duration.ZERO);
        add(response, REFRESH, "", "/admin", Duration.ZERO);
    }

    private void add(HttpServletResponse response, String name, String value, String path, Duration maxAge) {
        ResponseCookie cookie = ResponseCookie.from(name, value)
            .httpOnly(true)
            .secure(properties.security().secureCookies())
            .sameSite("Strict")
            .path(path)
            .maxAge(maxAge)
            .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }
}
