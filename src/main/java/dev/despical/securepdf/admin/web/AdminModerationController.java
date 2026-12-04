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

import dev.despical.securepdf.admin.ModerationService;
import dev.despical.securepdf.admin.auth.AdminPrincipal;
import dev.despical.securepdf.blocklist.BlockedHash;
import dev.despical.securepdf.blocklist.BlockedHashRepository;
import dev.despical.securepdf.document.Document;
import dev.despical.securepdf.document.DocumentRepository;
import dev.despical.securepdf.report.AbuseReportRepository;
import dev.despical.securepdf.report.ReportStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Abuse reports and the hash blocklist.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Controller
@RequiredArgsConstructor
public class AdminModerationController {

    private static final int PAGE_SIZE = 25;

    private final AbuseReportRepository reports;
    private final BlockedHashRepository blocklist;
    private final DocumentRepository documents;
    private final ModerationService moderation;
    private final AdminMapper mapper;

    @GetMapping("/admin/reports")
    public String reports(
        @RequestParam(defaultValue = "OPEN") ReportStatus status,
        @RequestParam(defaultValue = "0") int page,
        Model model
    ) {
        model.addAttribute("rows", reports.findByStatusOrderByCreatedAtDesc(status,
            PageRequest.of(Math.max(page, 0), PAGE_SIZE)).map(mapper::toRow));
        model.addAttribute("status", status);
        model.addAttribute("statuses", ReportStatus.values());
        return "admin/reports";
    }

    @PostMapping("/admin/reports/{id}/resolve")
    public String resolve(
        @PathVariable UUID id,
        @RequestParam boolean remove,
        @AuthenticationPrincipal AdminPrincipal me
    ) {
        moderation.resolveReport(id, remove, me);
        return "redirect:/admin/reports?flash=" + (remove ? "admin.flash.report-resolved" : "admin.flash.report-dismissed");
    }

    @GetMapping("/admin/blocklist")
    public String blocklist(@RequestParam(defaultValue = "0") int page, Model model) {
        Page<BlockedHash> rows = blocklist.findAllByOrderByCreatedAtDesc(PageRequest.of(Math.max(page, 0), PAGE_SIZE));
        model.addAttribute("rows", rows);
        model.addAttribute("matches", matches(rows.map(BlockedHash::getSha256).toList()));
        return "admin/blocklist";
    }

    /**
     * The newest document behind each blocked hash, so the list can say which file it was.
     */
    private Map<String, HashMatch> matches(List<String> hashes) {
        Map<String, HashMatch> matches = new HashMap<>();

        if (hashes.isEmpty()) {
            return matches;
        }

        for (Document document : documents.findByAnyHash(hashes)) {
            if (hashes.contains(document.getBlobSha256())) {
                matches.putIfAbsent(document.getBlobSha256(), new HashMatch(document.getId(), document.getOriginalFilename(), false));
            }

            String sanitized = document.getBlob().getSanitizedSha256();

            if (hashes.contains(sanitized)) {
                matches.putIfAbsent(sanitized, new HashMatch(document.getId(), document.getOriginalFilename(), true));
            }
        }

        return matches;
    }

    /**
     * @param sanitized whether the hash is the rebuilt copy's rather than the uploaded file's
     */
    public record HashMatch(UUID documentId, String filename, boolean sanitized) {
    }

    @PostMapping("/admin/blocklist")
    public String block(
        @RequestParam String sha256,
        @RequestParam(defaultValue = "") String reason,
        @AuthenticationPrincipal AdminPrincipal me
    ) {
        moderation.block(sha256, reason, me);
        return "redirect:/admin/blocklist?flash=admin.flash.hash-blocked";
    }

    @PostMapping("/admin/blocklist/{sha256}/delete")
    public String unblock(@PathVariable String sha256, @AuthenticationPrincipal AdminPrincipal me) {
        moderation.unblock(sha256, me);
        return "redirect:/admin/blocklist?flash=admin.flash.hash-unblocked";
    }
}
