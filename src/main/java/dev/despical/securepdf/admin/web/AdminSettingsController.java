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
import dev.despical.securepdf.audit.AuditAction;
import dev.despical.securepdf.audit.AuditLogRepository;
import dev.despical.securepdf.audit.AuditService;
import dev.despical.securepdf.cleanup.RetentionJob;
import dev.despical.securepdf.config.AppProperties;
import dev.despical.securepdf.settings.RuntimeSettings;
import dev.despical.securepdf.settings.SettingsService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;

/**
 * Runtime settings, manual retention runs and the audit log.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Controller
@RequiredArgsConstructor
public class AdminSettingsController {

    private static final int AUDIT_PAGE_SIZE = 50;

    private final SettingsService settings;
    private final RetentionJob retentionJob;
    private final AuditService audit;
    private final AuditLogRepository auditLogs;
    private final AppProperties properties;

    @GetMapping("/admin/settings")
    public String settings(Model model) {
        model.addAttribute("form", settings.current());
        model.addAttribute("hardMaxMb", properties.upload().hardMaxSize().toMegabytes());
        model.addAttribute("hardMaxPages", properties.upload().hardMaxPages());
        model.addAttribute("clamavEnabled", properties.clamav().enabled());
        return "admin/settings";
    }

    @PostMapping("/admin/settings")
    public String save(@Valid @ModelAttribute("form") RuntimeSettings form, BindingResult binding,
                       @AuthenticationPrincipal AdminPrincipal me, Model model) {
        if (binding.hasErrors()) {
            model.addAttribute("error", "admin.error.settings-invalid");
            model.addAttribute("hardMaxMb", properties.upload().hardMaxSize().toMegabytes());
            model.addAttribute("hardMaxPages", properties.upload().hardMaxPages());
            model.addAttribute("clamavEnabled", properties.clamav().enabled());
            return "admin/settings";
        }

        RuntimeSettings before = settings.current();
        RuntimeSettings saved = settings.update(form, me.username());
        String changes = before.describeChanges(saved);
        if (!changes.isEmpty()) {
            audit.record(me.username(), AuditAction.SETTINGS_UPDATED, null, changes);
        }
        return "redirect:/admin/settings?flash=admin.flash.saved";
    }

    @PostMapping("/admin/settings/retention")
    public String runRetention() {
        RetentionJob.Result result = retentionJob.runOnce();
        return "redirect:/admin/settings?flash=admin.flash.retention-done&expired=" + result.expired()
            + "&purged=" + result.purged();
    }

    @GetMapping("/admin/audit")
    public String audit(@RequestParam(required = false) String actor,
                        @RequestParam(required = false) AuditAction action,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                        @RequestParam(required = false) String tz,
                        @RequestParam(defaultValue = "0") int page, Model model) {
        String who = actor == null || actor.isBlank() ? null : actor.strip();
        ZoneId zone = zoneOf(tz);
        Instant start = from == null ? null : from.atStartOfDay(zone).toInstant();
        Instant end = to == null ? null : to.plusDays(1).atStartOfDay(zone).toInstant();

        model.addAttribute("rows", auditLogs.search(who, action, start, end, PageRequest.of(Math.max(page, 0), AUDIT_PAGE_SIZE)));
        model.addAttribute("actors", auditLogs.findActors());
        model.addAttribute("actions", AuditAction.values());
        model.addAttribute("actor", who);
        model.addAttribute("action", action);
        model.addAttribute("from", from);
        model.addAttribute("to", to);
        model.addAttribute("tz", zone.getId());
        model.addAttribute("filtered", who != null || action != null || from != null || to != null);
        return "admin/audit";
    }

    /** The admin's own time zone, sent by the browser, so a day means their day. */
    private static ZoneId zoneOf(String tz) {
        try {
            return tz == null || tz.isBlank() ? ZoneOffset.UTC : ZoneId.of(tz);
        } catch (DateTimeException exception) {
            return ZoneOffset.UTC;
        }
    }
}
