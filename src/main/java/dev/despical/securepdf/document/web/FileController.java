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

import dev.despical.securepdf.config.AppProperties;
import dev.despical.securepdf.document.DocumentService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

/**
 * Serves sanitized PDFs. Behind nginx the bytes are streamed by nginx itself
 * via {@code X-Accel-Redirect} (with range support for PDF.js); locally Spring
 * serves the resource directly, which also supports HTTP ranges.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Controller
@RequiredArgsConstructor
public class FileController {

    private final DocumentService documentService;
    private final AppProperties properties;

    @GetMapping("/files/{id}")
    public ResponseEntity<Resource> file(@PathVariable UUID id, @RequestParam("t") String token,
                                         @RequestParam(defaultValue = "false") boolean download,
                                         @RequestHeader(value = "X-Delete-Token", required = false) String deleteToken) {
        // Only the uploader, sending the delete token, gets the file with every page.
        DocumentService.StoredFile file = documentService.resolveFile(id, token, deleteToken);

        if (download) {
            documentService.registerDownload(id);
        }

        ContentDisposition disposition = (download ? ContentDisposition.attachment() : ContentDisposition.inline())
            .filename(file.downloadName(), StandardCharsets.UTF_8)
            .build();

        ResponseEntity.BodyBuilder response = ResponseEntity.ok()
            .contentType(MediaType.APPLICATION_PDF)
            .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
            .header("X-Content-Type-Options", "nosniff")
            .header("Content-Security-Policy", "sandbox; default-src 'none'")
            .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate())
            .eTag('"' + file.sha256() + '"')
            .varyBy("X-Delete-Token");

        AppProperties.Storage storage = properties.storage();

        if (storage.accelRedirect()) {
            return response.header("X-Accel-Redirect", storage.accelPrefix() + file.storageKey()).build();
        }

        return response.body(new FileSystemResource(file.path()));
    }
}
