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
import dev.despical.securepdf.admin.user.AdminRole;
import dev.despical.securepdf.admin.user.AdminUserRepository;
import dev.despical.securepdf.admin.user.AdminUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.UUID;

/**
 * Admin account management, owners only.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Controller
@RequiredArgsConstructor
public class AdminUserController {

    private final AdminUserRepository admins;
    private final AdminUserService adminUsers;
    private final AdminMapper mapper;

    @GetMapping("/admin/admins")
    public String list(Model model) {
        model.addAttribute("rows", mapper.toAdminRows(admins.findAllByOrderByCreatedAtAsc()));
        model.addAttribute("roles", AdminRole.values());
        return "admin/admins";
    }

    /**
     * Renders the list directly instead of redirecting so the one time
     * temporary password never travels through a URL.
     */
    @PostMapping("/admin/admins")
    public String create(
        @RequestParam String username,
        @RequestParam(defaultValue = "") String displayName,
        @RequestParam AdminRole role,
        @AuthenticationPrincipal AdminPrincipal me,
        Model model
    ) {
        String temporary = adminUsers.create(username, displayName, role, me);
        model.addAttribute("createdUsername", username.strip());
        model.addAttribute("temporaryPassword", temporary);
        return list(model);
    }

    @PostMapping("/admin/admins/{id}/enabled")
    public String setEnabled(
        @PathVariable UUID id,
        @RequestParam boolean enabled,
        @AuthenticationPrincipal AdminPrincipal me
    ) {
        adminUsers.setEnabled(id, enabled, me);
        return "redirect:/admin/admins?flash=admin.flash.saved";
    }

    @PostMapping("/admin/admins/{id}/role")
    public String setRole(
        @PathVariable UUID id,
        @RequestParam AdminRole role,
        @AuthenticationPrincipal AdminPrincipal me
    ) {
        adminUsers.setRole(id, role, me);
        return "redirect:/admin/admins?flash=admin.flash.saved";
    }

    @PostMapping("/admin/admins/{id}/reset-2fa")
    public String resetSecondFactor(@PathVariable UUID id, @AuthenticationPrincipal AdminPrincipal me) {
        adminUsers.resetSecondFactor(id, me);
        return "redirect:/admin/admins?flash=admin.flash.totp-reset";
    }

    @PostMapping("/admin/admins/{id}/delete")
    public String delete(@PathVariable UUID id, @AuthenticationPrincipal AdminPrincipal me) {
        adminUsers.delete(id, me);
        return "redirect:/admin/admins?flash=admin.flash.admin-deleted";
    }
}
