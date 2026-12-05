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
import dev.despical.securepdf.admin.auth.token.AuthCookies;
import dev.despical.securepdf.admin.auth.token.JWTService;
import dev.despical.securepdf.admin.auth.token.RefreshTokenService;
import dev.despical.securepdf.admin.auth.totp.TOTPService;
import dev.despical.securepdf.admin.user.AdminUser;
import dev.despical.securepdf.admin.user.AdminUserService;
import dev.despical.securepdf.qr.QRCodeService;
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
 * The signed in admin's own account: display name, password and two factor
 * authentication.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Controller
@RequiredArgsConstructor
public class AdminAccountController {

    private final AdminUserService adminUsers;
    private final TOTPService totp;
    private final QRCodeService qrCodes;
    private final AuthCookies cookies;
    private final JWTService jwtService;
    private final RefreshTokenService refreshTokens;

    @GetMapping("/admin/account")
    public String account(@AuthenticationPrincipal AdminPrincipal me, Model model) {
        AdminUser user = adminUsers.require(me.id());
        model.addAttribute("user", user);
        model.addAttribute("minPasswordLength", AdminUserService.MIN_PASSWORD_LENGTH);
        return "admin/account";
    }

    @PostMapping("/admin/account/profile")
    public String changeDisplayName(
        @AuthenticationPrincipal AdminPrincipal me,
        @RequestParam(defaultValue = "") String displayName
    ) {
        adminUsers.changeDisplayName(me, displayName);
        return "redirect:/admin/account?flash=admin.flash.saved";
    }

    @PostMapping("/admin/account/password")
    public String changePassword(
        @AuthenticationPrincipal AdminPrincipal me,
        @RequestParam(defaultValue = "") String current,
        @RequestParam(defaultValue = "") String next,
        @RequestParam(defaultValue = "") String confirm,
        @CookieValue(name = AuthCookies.REFRESH, required = false) String refreshToken,
        HttpServletResponse response
    ) {
        if (!next.equals(confirm)) {
            return "redirect:/admin/account?error=admin.error.password-mismatch";
        }

        boolean remember = refreshTokens.isRemembered(refreshToken);
        adminUsers.changePassword(me, current, next);
        // All sessions were revoked, so this browser gets a new one and stays signed in.
        cookies.writeSession(response, jwtService.issue(adminUsers.require(me.id())),
            refreshTokens.issue(me.id(), remember), remember);
        return "redirect:/admin/account?flash=admin.flash.password-changed";
    }

    @PostMapping("/admin/account/2fa/setup")
    public String beginSetup(@AuthenticationPrincipal AdminPrincipal me, Model model) {
        String secret = adminUsers.beginTotpSetup(me);
        model.addAttribute("totpSecret", secret.replaceAll("(.{4})", "$1 ").strip());
        model.addAttribute("totpQr", qrCodes.svg(totp.otpAuthUri(secret, me.username())));
        return account(me, model);
    }

    @PostMapping("/admin/account/2fa/enable")
    public String enable(@AuthenticationPrincipal AdminPrincipal me, @RequestParam(defaultValue = "") String code) {
        adminUsers.enableTotp(me, code);
        return "redirect:/admin/account?flash=admin.flash.totp-enabled";
    }

    @PostMapping("/admin/account/2fa/disable")
    public String disable(@AuthenticationPrincipal AdminPrincipal me, @RequestParam(defaultValue = "") String code) {
        adminUsers.disableTotp(me, code);
        return "redirect:/admin/account?flash=admin.flash.totp-disabled";
    }
}
