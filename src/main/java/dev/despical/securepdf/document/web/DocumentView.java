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

package dev.despical.securepdf.document.web;

import dev.despical.securepdf.pdf.edit.PDFMetadata;
import dev.despical.securepdf.pdf.sanitize.ThreatReport;

import java.time.Instant;
import java.util.UUID;

/**
 * Everything the viewer template needs about one document. Sizes, hashes and
 * the page count describe the file everyone sees, which has the uploader's
 * page changes when there are any; {@code pageOrder} lists them (null when
 * unchanged).
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
public record DocumentView(
    UUID id,
    String filename,
    String shareUrl,
    String fileUrl,
    String downloadUrl,
    String accessToken,
    Instant createdAt,
    Instant expiresAt,
    boolean oneTime,
    boolean passwordProtected,
    boolean editable,
    String forkedFrom,
    String marks,
    long viewCount,
    long downloadCount,
    long originalSize,
    long sanitizedSize,
    String originalSha256,
    String sanitizedSha256,
    int pageCount,
    String pageOrder,
    ThreatReport report,
    PDFMetadata metadata
) {
}
