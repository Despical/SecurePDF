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

package dev.despical.securepdf.admin;

import java.util.Locale;

import dev.despical.securepdf.admin.auth.AdminPrincipal;
import dev.despical.securepdf.audit.AuditAction;
import dev.despical.securepdf.audit.AuditService;
import dev.despical.securepdf.blocklist.BlockedHash;
import dev.despical.securepdf.blocklist.BlockedHashRepository;
import dev.despical.securepdf.document.Document;
import dev.despical.securepdf.document.DocumentRepository;
import dev.despical.securepdf.document.DocumentStatus;
import dev.despical.securepdf.report.AbuseReport;
import dev.despical.securepdf.report.AbuseReportRepository;
import dev.despical.securepdf.report.ReportStatus;
import dev.despical.securepdf.stats.StatsService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Content moderation: taking documents down, blocking content hashes and
 * handling abuse reports.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Service
@RequiredArgsConstructor
public class ModerationService {

    private final DocumentRepository documents;
    private final BlockedHashRepository blocklist;
    private final AbuseReportRepository reports;
    private final AuditService audit;
    private final StatsService stats;

    /**
     * Takes a document down. With {@code blockContent} the original hash is
     * also blocklisted and every other live link to the same content is
     * removed as well.
     */
    @Transactional
    public void removeDocument(UUID id, boolean blockContent, String reason, AdminPrincipal actor) {
        Document document = documents.findById(id).orElseThrow(() -> new AdminException("admin.error.not-found"));
        Instant now = Instant.now();

        if (document.getStatus().isLive()) {
            document.close(DocumentStatus.REMOVED, now);
        }

        audit.record(actor.username(), AuditAction.DOCUMENT_REMOVED, id.toString(), reason);

        if (blockContent) {
            block(document.getBlobSha256(), reason == null || reason.isBlank() ? "Removed document " + id : reason,
                actor);

            for (Document other : documents.findByBlobSha256AndStatusIn(document.getBlobSha256(),
                List.of(DocumentStatus.ACTIVE, DocumentStatus.CONSUMED))) {
                other.close(DocumentStatus.REMOVED, now);
            }
        }

        stats.invalidate();
    }

    @Transactional
    public void block(String sha256, String reason, AdminPrincipal actor) {
        String normalized = sha256 == null ? "" : sha256.strip().toLowerCase(Locale.ROOT);

        if (!normalized.matches("[0-9a-f]{64}")) {
            throw new AdminException("admin.error.hash-format");
        }

        if (blocklist.existsById(normalized)) {
            return;
        }

        BlockedHash blocked = new BlockedHash();
        blocked.setSha256(normalized);
        blocked.setReason(reason == null || reason.isBlank() ? "-" : reason.strip());
        blocked.setCreatedBy(actor.username());
        blocked.setCreatedAt(Instant.now());
        blocklist.save(blocked);
        audit.record(actor.username(), AuditAction.HASH_BLOCKED, normalized, reason);
    }

    @Transactional
    public void unblock(String sha256, AdminPrincipal actor) {
        blocklist.deleteById(sha256);
        audit.record(actor.username(), AuditAction.HASH_UNBLOCKED, sha256, null);
    }

    /**
     * @param remove true takes the reported document down (and blocks its
     *               content), false dismisses the report
     */
    @Transactional
    public void resolveReport(UUID reportId, boolean remove, AdminPrincipal actor) {
        AbuseReport report = reports.findById(reportId)
            .orElseThrow(() -> new AdminException("admin.error.not-found"));

        if (report.getStatus() != ReportStatus.OPEN) {
            return;
        }

        Instant now = Instant.now();

        if (remove) {
            removeDocument(report.getDocumentId(), true, "Report " + report.getReason(), actor);
            report.setStatus(ReportStatus.RESOLVED);
            report.setResolution("REMOVED");
            audit.record(actor.username(), AuditAction.REPORT_RESOLVED, reportId.toString(), null);
        } else {
            report.setStatus(ReportStatus.DISMISSED);
            report.setResolution("DISMISSED");
            audit.record(actor.username(), AuditAction.REPORT_DISMISSED, reportId.toString(), null);
        }

        report.setResolvedBy(actor.username());
        report.setResolvedAt(now);
    }
}
