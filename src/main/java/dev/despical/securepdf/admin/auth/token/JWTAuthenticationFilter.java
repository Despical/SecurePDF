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

import dev.despical.securepdf.admin.auth.AdminPrincipal;
import dev.despical.securepdf.admin.user.AdminUser;
import dev.despical.securepdf.admin.user.AdminUserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Authenticates admin requests from the access token cookie. When the access
 * token is missing or expired but a refresh token is present, the refresh
 * token is rotated transparently and a new access token is issued, so admins
 * stay signed in for the refresh token lifetime without long lived JWTs.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@RequiredArgsConstructor
public class JWTAuthenticationFilter extends OncePerRequestFilter {

    private final JWTService jwtService;
    private final RefreshTokenService refreshTokens;
    private final AdminUserRepository admins;
    private final AuthCookies cookies;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/admin");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
        throws ServletException, IOException {
        Optional<UUID> adminId = jwtService.verify(cookie(request, AuthCookies.ACCESS));

        if (adminId.isEmpty()) {
            adminId = refresh(request, response);
        }

        adminId.flatMap(admins::findById)
            .filter(AdminUser::isEnabled)
            .filter(user -> !user.isLocked(Instant.now()))
            .ifPresent(this::authenticate);

        chain.doFilter(request, response);
    }

    private Optional<UUID> refresh(HttpServletRequest request, HttpServletResponse response) {
        String refreshToken = cookie(request, AuthCookies.REFRESH);

        if (refreshToken == null) {
            return Optional.empty();
        }

        Optional<RefreshTokenService.Rotation> rotation;

        try {
            rotation = refreshTokens.rotate(refreshToken);
        } catch (RuntimeException exception) {
            return Optional.empty();
        }

        if (rotation.isEmpty()) {
            cookies.clearSession(response);
            return Optional.empty();
        }

        RefreshTokenService.Rotation rotated = rotation.get();
        Optional<AdminUser> user = admins.findById(rotated.adminId()).filter(AdminUser::isEnabled);

        if (user.isEmpty()) {
            refreshTokens.revoke(rotated.token());
            cookies.clearSession(response);
            return Optional.empty();
        }

        cookies.writeSession(response, jwtService.issue(user.get()), rotated.token(), rotated.remember());
        return Optional.of(rotated.adminId());
    }

    private void authenticate(AdminUser user) {
        AdminPrincipal principal = AdminPrincipal.of(user);
        UsernamePasswordAuthenticationToken authentication = UsernamePasswordAuthenticationToken.authenticated(
            principal, null, List.of(new SimpleGrantedAuthority(user.getRole().authority())));

        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
    }

    private static String cookie(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();

        if (cookies == null) {
            return null;
        }

        for (Cookie cookie : cookies) {
            if (name.equals(cookie.getName()) && !cookie.getValue().isBlank()) {
                return cookie.getValue();
            }
        }

        return null;
    }
}
