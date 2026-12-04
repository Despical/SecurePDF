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

import dev.despical.securepdf.admin.user.AdminRole;
import dev.despical.securepdf.admin.user.AdminUser;
import dev.despical.securepdf.document.Document;
import dev.despical.securepdf.document.DocumentStatus;
import dev.despical.securepdf.pdf.sanitize.RiskLevel;
import dev.despical.securepdf.report.AbuseReport;
import dev.despical.securepdf.report.ReportReason;
import dev.despical.securepdf.report.ReportStatus;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Entity to view model mappings for admin tables.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Mapper
public interface AdminMapper {

    @Mapping(target = "filename", source = "originalFilename")
    @Mapping(target = "riskLevel", source = "blob.riskLevel")
    @Mapping(target = "riskScore", source = "blob.riskScore")
    @Mapping(target = "removedCount", source = "blob.removedCount")
    @Mapping(target = "pageCount", source = "blob.pageCount")
    @Mapping(target = "size", source = "blob.sanitizedSize")
    @Mapping(target = "filePresent", source = "blob.filePresent")
    @Mapping(target = "sha256", source = "blobSha256")
    @Mapping(target = "sanitizedSha256", source = "blob.sanitizedSha256")
    DocumentRow toRow(Document document);

    List<DocumentRow> toDocumentRows(List<Document> documents);

    AdminRow toRow(AdminUser user);

    List<AdminRow> toAdminRows(List<AdminUser> users);

    @Mapping(target = "filename", source = "document.originalFilename")
    @Mapping(target = "documentStatus", source = "document.status")
    ReportRow toRow(AbuseReport report);

    record DocumentRow(UUID id, String filename, DocumentStatus status, RiskLevel riskLevel, int riskScore,
                       int removedCount, int pageCount, long size, long viewCount, boolean oneTime,
                       boolean passwordProtected, boolean filePresent, String sha256, String sanitizedSha256,
                       Instant createdAt, Instant expiresAt, Instant closedAt) {

        /**
         * Hashes that can be blocked for this row: the uploaded file and its rebuilt copy.
         */
        public List<String> hashes() {
            return sanitizedSha256 == null ? List.of(sha256) : List.of(sha256, sanitizedSha256);
        }
    }

    record AdminRow(UUID id, String username, String displayName, AdminRole role, boolean enabled,
                    boolean totpEnabled, boolean mustChangePassword, Instant lockedUntil, Instant lastLoginAt,
                    Instant createdAt) {

        public boolean locked() {
            return lockedUntil != null && lockedUntil.isAfter(Instant.now());
        }
    }

    record ReportRow(UUID id, UUID documentId, String filename, DocumentStatus documentStatus, ReportReason reason,
                     String details, ReportStatus status, Instant createdAt, String resolvedBy, Instant resolvedAt,
                     String resolution) {
    }
}
