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

import dev.despical.securepdf.admin.AdminException;
import dev.despical.securepdf.admin.ModerationService;
import dev.despical.securepdf.admin.auth.AdminPrincipal;
import dev.despical.securepdf.blocklist.BlockedHashRepository;
import dev.despical.securepdf.document.Document;
import dev.despical.securepdf.document.DocumentRepository;
import dev.despical.securepdf.document.DocumentService;
import dev.despical.securepdf.document.DocumentStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.UUID;

/**
 * Document search, details and take downs.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Controller
@RequiredArgsConstructor
public class AdminDocumentController {

    private static final int PAGE_SIZE = 25;
    private static final int BULK_LIMIT = 100;

    private final DocumentRepository documents;
    private final DocumentService documentService;
    private final BlockedHashRepository blocklist;
    private final ModerationService moderation;
    private final AdminMapper mapper;

    @GetMapping("/admin/documents")
    public String list(@RequestParam(required = false) String q,
                       @RequestParam(required = false) DocumentStatus status,
                       @RequestParam(defaultValue = "0") int page, Model model) {
        String query = q == null || q.isBlank() ? null : q.strip();
        Page<Document> result = documents.search(status, query,
            PageRequest.of(Math.max(page, 0), PAGE_SIZE, Sort.by(Sort.Direction.DESC, "createdAt")));

        Page<AdminMapper.DocumentRow> rows = result.map(mapper::toRow);
        model.addAttribute("rows", rows);
        model.addAttribute("blockedHashes", blocklist.findBlocked(rows.stream().flatMap(row -> row.hashes().stream()).toList()));
        model.addAttribute("q", query);
        model.addAttribute("status", status);
        model.addAttribute("statuses", DocumentStatus.values());
        return "admin/documents";
    }

    @GetMapping("/admin/documents/{id}")
    public String detail(@PathVariable UUID id, Model model) {
        Document document = documents.findWithBlobById(id)
            .orElseThrow(() -> new AdminException("admin.error.not-found"));

        AdminMapper.DocumentRow row = mapper.toRow(document);
        model.addAttribute("row", row);
        model.addAttribute("blockedHashes", blocklist.findBlocked(row.hashes()));
        model.addAttribute("blob", document.getBlob());
        model.addAttribute("report", documentService.report(document.getBlob()));
        model.addAttribute("metadata", documentService.metadata(document.getBlob()));
        model.addAttribute("blocked", blocklist.existsById(document.getBlobSha256()));
        return "admin/document";
    }

    @PostMapping("/admin/documents/{id}/remove")
    public String remove(@PathVariable UUID id, @RequestParam(defaultValue = "false") boolean block,
                         @RequestParam(defaultValue = "") String reason,
                         @AuthenticationPrincipal AdminPrincipal me) {
        moderation.removeDocument(id, block, reason, me);
        return "redirect:/admin/documents/" + id + "?flash=admin.flash.document-removed";
    }

    @PostMapping("/admin/documents/bulk-remove")
    public String bulkRemove(@RequestParam(name = "ids", required = false) List<UUID> ids,
                             @RequestParam(defaultValue = "false") boolean block,
                             @RequestParam(defaultValue = "") String reason,
                             @AuthenticationPrincipal AdminPrincipal me) {
        List<UUID> selected = ids == null ? List.of() : ids.stream().distinct().limit(BULK_LIMIT).toList();

        for (UUID id : selected) {
            moderation.removeDocument(id, block, reason, me);
        }

        return "redirect:/admin/documents?flash=admin.flash.documents-removed&expired=" + selected.size();
    }
}
