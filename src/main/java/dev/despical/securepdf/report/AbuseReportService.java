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

package dev.despical.securepdf.report;

import dev.despical.securepdf.common.ClientIP;
import dev.despical.securepdf.common.error.APIException;
import dev.despical.securepdf.config.AppProperties;
import dev.despical.securepdf.document.DocumentRepository;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Accepts abuse reports from visitors. A reporter can file one report per
 * document per day, duplicates are silently accepted and dropped.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Service
@RequiredArgsConstructor
public class AbuseReportService {

    private final AbuseReportRepository reports;
    private final DocumentRepository documents;
    private final AppProperties properties;

    @Transactional
    public void submit(UUID documentId, ReportRequest request, HttpServletRequest http) {
        if (!documents.existsById(documentId)) {
            throw APIException.notFound();
        }

        String reporter = ClientIP.hashed(http, properties.security().linkSecret());
        Instant now = Instant.now();

        if (reports.existsByDocumentIdAndReporterHashAndCreatedAtAfter(documentId, reporter,
            now.minus(Duration.ofDays(1)))) {
            return;
        }

        AbuseReport report = new AbuseReport();
        report.setDocumentId(documentId);
        report.setReason(request.reason());
        report.setDetails(request.details() == null || request.details().isBlank() ? null : request.details().strip());
        report.setStatus(ReportStatus.OPEN);
        report.setReporterHash(reporter);
        report.setCreatedAt(now);
        reports.save(report);
    }
}
