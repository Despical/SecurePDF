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

import dev.despical.securepdf.admin.monitoring.MonitoringService;
import dev.despical.securepdf.audit.AuditLogRepository;
import dev.despical.securepdf.blocklist.BlockedHashRepository;
import dev.despical.securepdf.document.DocumentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.util.List;

/**
 * Admin landing page with statistics and system health.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Controller
@RequiredArgsConstructor
public class AdminDashboardController {

    private final MonitoringService monitoring;
    private final DocumentRepository documents;
    private final AuditLogRepository auditLogs;
    private final BlockedHashRepository blocklist;
    private final AdminMapper mapper;

    @GetMapping("/admin")
    public String dashboard(Model model) {
        model.addAttribute("dash", monitoring.dashboard());
        List<AdminMapper.DocumentRow> recent = mapper.toDocumentRows(documents.findTop8ByOrderByCreatedAtDesc());
        model.addAttribute("recent", recent);
        model.addAttribute("blockedHashes", blocklist.findBlocked(recent.stream().flatMap(row -> row.hashes().stream()).toList()));
        model.addAttribute("activity", auditLogs.findTop6ByOrderByIdDesc());
        return "admin/dashboard";
    }
}
