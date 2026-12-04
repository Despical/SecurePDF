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

package dev.despical.securepdf.admin.web;

import dev.despical.securepdf.admin.auth.AdminPrincipal;
import dev.despical.securepdf.admin.auth.LoginService;
import dev.despical.securepdf.admin.auth.token.AuthCookies;
import dev.despical.securepdf.admin.auth.token.JWTService;
import dev.despical.securepdf.admin.auth.token.RefreshTokenService;
import dev.despical.securepdf.audit.AuditAction;
import dev.despical.securepdf.audit.AuditService;
import dev.despical.securepdf.common.ClientIP;
import dev.despical.securepdf.common.error.APIException;
import dev.despical.securepdf.ratelimit.RateLimitService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Sign in (password, then optional TOTP) and sign out.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Controller
@RequiredArgsConstructor
public class AdminAuthController {

    private final LoginService loginService;
    private final JWTService jwtService;
    private final RefreshTokenService refreshTokens;
    private final AuthCookies cookies;
    private final RateLimitService rateLimits;
    private final AuditService audit;

    @GetMapping("/admin/login")
    public String loginPage(@AuthenticationPrincipal AdminPrincipal principal) {
        return principal != null ? "redirect:/admin" : "admin/login";
    }

    @PostMapping("/admin/login")
    public String login(@RequestParam(defaultValue = "") String username,
                        @RequestParam(defaultValue = "") String password,
                        @RequestParam(defaultValue = "false") boolean remember,
                        HttpServletRequest request, HttpServletResponse response, Model model) {
        if (!allowAttempt(request, response, model)) {
            return "admin/login";
        }

        LoginService.Outcome outcome = loginService.authenticate(username, password);
        model.addAttribute("username", username);

        return switch (outcome.status()) {
            case SUCCESS -> signIn(outcome, response, remember);
            case TOTP_REQUIRED -> {
                cookies.writePending(response, outcome.pendingToken(), LoginService.pendingTtl(), remember);
                yield "redirect:/admin/login/2fa";
            }
            case LOCKED -> {
                model.addAttribute("error", "admin.login.locked");
                yield "admin/login";
            }
            default -> {
                model.addAttribute("error", "admin.login.invalid");
                yield "admin/login";
            }
        };
    }

    @GetMapping("/admin/login/2fa")
    public String secondFactorPage(@CookieValue(name = AuthCookies.PENDING_2FA, required = false) String pending) {
        return pending == null ? "redirect:/admin/login" : "admin/login-2fa";
    }

    @PostMapping("/admin/login/2fa")
    public String secondFactor(@CookieValue(name = AuthCookies.PENDING_2FA, required = false) String pending,
                               @CookieValue(name = AuthCookies.PENDING_REMEMBER, required = false) String remember,
                               @RequestParam(defaultValue = "") String code,
                               HttpServletRequest request, HttpServletResponse response, Model model) {
        if (!allowAttempt(request, response, model)) {
            return "admin/login-2fa";
        }

        LoginService.Outcome outcome = loginService.verifySecondFactor(pending, code);

        return switch (outcome.status()) {
            case SUCCESS -> {
                cookies.clearPending(response);
                yield signIn(outcome, response, "1".equals(remember));
            }
            case FAILED -> {
                model.addAttribute("error", "admin.login.invalid-code");
                yield "admin/login-2fa";
            }
            case LOCKED -> {
                cookies.clearPending(response);
                model.addAttribute("error", "admin.login.locked");
                yield "admin/login";
            }
            default -> {
                cookies.clearPending(response);
                model.addAttribute("error", "admin.login.expired");
                yield "admin/login";
            }
        };
    }

    @PostMapping("/admin/logout")
    public String logout(@AuthenticationPrincipal AdminPrincipal principal,
                         @CookieValue(name = AuthCookies.REFRESH, required = false) String refreshToken,
                         HttpServletResponse response) {
        refreshTokens.revoke(refreshToken);
        cookies.clearSession(response);

        if (principal != null) {
            audit.record(principal.username(), AuditAction.LOGOUT, null, null);
        }

        return "redirect:/admin/login?flash=admin.flash.signed-out";
    }

    private String signIn(LoginService.Outcome outcome, HttpServletResponse response, boolean remember) {
        cookies.writeSession(response, jwtService.issue(outcome.user()),
            refreshTokens.issue(outcome.user().getId(), remember), remember);
        cookies.clearCsrf(response);
        return "redirect:/admin";
    }

    private boolean allowAttempt(HttpServletRequest request, HttpServletResponse response, Model model) {
        try {
            rateLimits.consume(RateLimitService.Limit.LOGIN, ClientIP.of(request), response);
            return true;
        } catch (APIException exception) {
            response.setStatus(429);
            model.addAttribute("error", "admin.login.rate-limited");
            return false;
        }
    }
}
