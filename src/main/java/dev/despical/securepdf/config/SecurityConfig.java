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

package dev.despical.securepdf.config;

import dev.despical.securepdf.admin.auth.token.AuthCookies;
import dev.despical.securepdf.admin.auth.token.JWTAuthenticationFilter;
import dev.despical.securepdf.admin.auth.token.JWTService;
import dev.despical.securepdf.admin.auth.token.RefreshTokenService;
import dev.despical.securepdf.admin.user.AdminUserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.session.NullAuthenticatedSessionStrategy;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestHandler;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;

import java.time.Duration;
import java.util.function.Supplier;

/**
 * Security wiring. The public site needs no authentication at all, only the
 * admin panel is protected by the JWT cookie filter. Sessions are disabled
 * everywhere, CSRF protection uses a cookie token so it works statelessly.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

    @Bean
    PasswordEncoder passwordEncoder() {
        return Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, JWTService jwtService,
                                            RefreshTokenService refreshTokens, AdminUserRepository admins,
                                            AuthCookies cookies, AppProperties properties) throws Exception {
        CookieCsrfTokenRepository csrfRepository = new CookieCsrfTokenRepository();
        csrfRepository.setCookieName(AuthCookies.CSRF);
        csrfRepository.setCookieCustomizer(cookie -> cookie
            .httpOnly(true)
            .secure(properties.security().secureCookies())
            .sameSite("Strict"));

        // Pages with forms (admin and the unlock page) load the token before they are written. Spring
        // defers it until a form asks for it, and by then a large page has already started streaming, so
        // its cookie could no longer be set. Other pages keep the lazy token and set no cookie.
        XorCsrfTokenRequestAttributeHandler xorHandler = new XorCsrfTokenRequestAttributeHandler();
        CsrfTokenRequestHandler csrfRequestHandler = new CsrfTokenRequestHandler() {
            @Override
            public void handle(HttpServletRequest request, HttpServletResponse response, Supplier<CsrfToken> token) {
                xorHandler.handle(request, response, token);

                String path = request.getRequestURI();

                if (path.startsWith("/admin") || path.startsWith("/d/")) {
                    token.get();
                }
            }

            @Override
            public String resolveCsrfTokenValue(HttpServletRequest request, CsrfToken token) {
                return xorHandler.resolveCsrfTokenValue(request, token);
            }
        };

        http
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .requestCache(AbstractHttpConfigurer::disable)
            .formLogin(AbstractHttpConfigurer::disable)
            .httpBasic(AbstractHttpConfigurer::disable)
            .logout(AbstractHttpConfigurer::disable)
            .anonymous(_ -> {
            })
            .csrf(csrf -> csrf
                .csrfTokenRepository(csrfRepository)
                .csrfTokenRequestHandler(csrfRequestHandler)
                // Sessions are stateless, so Spring would see every signed in request as a new
                // sign in and replace the token, leaving forms with one the cookie no longer has.
                // The token is replaced once, at sign in, by AdminAuthController instead.
                .sessionAuthenticationStrategy(new NullAuthenticatedSessionStrategy())
                .ignoringRequestMatchers("/api/**"))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/admin/login", "/admin/login/**").permitAll()
                .requestMatchers("/admin/admins", "/admin/admins/**").hasRole("OWNER")
                .requestMatchers("/admin", "/admin/**").hasAnyRole("OWNER", "ADMIN")
                .anyRequest().permitAll())
            .exceptionHandling(exceptions -> exceptions
                .authenticationEntryPoint(new LoginUrlAuthenticationEntryPoint("/admin/login")))
            .headers(headers -> headers
                .frameOptions(frame -> frame.deny())
                .referrerPolicy(referrer -> referrer
                    .policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                .httpStrictTransportSecurity(hsts -> hsts
                    .includeSubDomains(true)
                    .maxAgeInSeconds(Duration.ofDays(365).toSeconds())))
            .addFilterBefore(new JWTAuthenticationFilter(jwtService, refreshTokens, admins, cookies),
                UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }
}
