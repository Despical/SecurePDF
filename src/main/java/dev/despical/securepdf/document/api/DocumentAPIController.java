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

package dev.despical.securepdf.document.api;

import dev.despical.securepdf.common.ShortID;
import dev.despical.securepdf.common.error.APIException;
import dev.despical.securepdf.common.error.ErrorCode;
import dev.despical.securepdf.config.AppProperties;
import dev.despical.securepdf.document.AccessTokenService;
import dev.despical.securepdf.document.Document;
import dev.despical.securepdf.document.DocumentMapper;
import dev.despical.securepdf.document.DocumentRepository;
import dev.despical.securepdf.document.DocumentService;
import dev.despical.securepdf.document.PageLayoutService;
import dev.despical.securepdf.document.api.request.ExportRequest;
import dev.despical.securepdf.document.api.request.ForkRequest;
import dev.despical.securepdf.document.api.request.MarksRequest;
import dev.despical.securepdf.document.api.request.MetadataUpdateRequest;
import dev.despical.securepdf.document.api.request.PageOrderRequest;
import dev.despical.securepdf.document.api.request.SharedMark;
import dev.despical.securepdf.document.api.request.SharingUpdateRequest;
import dev.despical.securepdf.document.api.response.DocumentStatusResponse;
import dev.despical.securepdf.document.api.response.PageLayoutResponse;
import dev.despical.securepdf.document.api.response.UploadResponse;
import dev.despical.securepdf.pdf.edit.DocumentExporter;
import dev.despical.securepdf.pdf.edit.MarkPainter;
import dev.despical.securepdf.pdf.edit.MetadataEditor;
import dev.despical.securepdf.pdf.edit.PageEditor;
import dev.despical.securepdf.report.AbuseReportService;
import dev.despical.securepdf.report.ReportRequest;
import dev.despical.securepdf.stats.StatsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.awt.Color;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Public JSON API. Everything the web UI does goes through here, so the API is
 * usable from scripts as well.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1")
@Tag(name = "Documents", description = "Upload, inspect and delete sanitized PDFs")
public class DocumentAPIController {

    public static final String ACCESS_TOKEN_HEADER = "X-Access-Token";
    public static final String DELETE_TOKEN_HEADER = "X-Delete-Token";

    private final DocumentService documentService;
    private final DocumentRepository documents;
    private final DocumentMapper mapper;
    private final MetadataEditor metadataEditor;
    private final PageEditor pageEditor;
    private final PageLayoutService pageLayouts;
    private final DocumentExporter exporter;
    private final AccessTokenService tokens;
    private final AbuseReportService reports;
    private final StatsService stats;
    private final AppProperties properties;
    private final JsonMapper jsonMapper;

    @Operation(summary = "Upload a PDF", description = """
        Scans, sanitizes and stores the file. Send an Idempotency-Key header to make retries safe: \
        repeating a request with the same key returns the original response.""")
    @PostMapping(path = "/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<UploadResponse> upload(@RequestParam("file") MultipartFile file,
                                                 @RequestParam(required = false) Integer retentionDays,
                                                 @RequestParam(required = false) String password,
                                                 @RequestParam(defaultValue = "false") boolean oneTime,
                                                 HttpServletRequest request) {
        if (password != null && password.length() > 128) {
            throw APIException.badRequest(ErrorCode.VALIDATION);
        }

        DocumentService.UploadResult result = documentService.upload(file,
            new DocumentService.UploadOptions(retentionDays, password, oneTime), request);
        stats.invalidate();

        UploadResponse body = mapper.toUploadResponse(result.document(), result.blob(), result.deleteToken(),
            result.deduplicated(), properties.baseUrlNoSlash());
        return ResponseEntity.created(URI.create(body.url())).body(body);
    }

    @Operation(summary = "Get the public state of a share link")
    @GetMapping("/documents/{id}")
    public DocumentStatusResponse status(@PathVariable UUID id) {
        Document document = documents.findById(id).orElseThrow(APIException::notFound);
        return mapper.toStatusResponse(document);
    }

    @Operation(summary = "Delete a document early using its delete token")
    @DeleteMapping("/documents/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id,
                                       @RequestHeader(DELETE_TOKEN_HEADER) String deleteToken) {
        documentService.deleteByUploader(id, deleteToken);
        stats.invalidate();
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "How often the link was opened and downloaded", description = """
        Uploader only: send the delete token. Opens, downloads, the last open and how many opens came         from each kind of device; nothing that identifies a visitor is kept.""")
    @GetMapping("/documents/{id}/stats")
    public DocumentService.Stats documentStats(@PathVariable UUID id,
                                       @RequestHeader(DELETE_TOKEN_HEADER) String deleteToken) {
        return documentService.stats(id, deleteToken);
    }

    @Operation(summary = "Change how a link is shared", description = """
        Uploader only: send the delete token. Retention counts from the upload time; a blank         password removes the password, an omitted one keeps it.""")
    @PatchMapping("/documents/{id}/sharing")
    public DocumentStatusResponse updateSharing(@PathVariable UUID id,
                                                @RequestHeader(DELETE_TOKEN_HEADER) String deleteToken,
                                                @Valid @RequestBody SharingUpdateRequest request) {
        Document document = documentService.updateSharing(id, deleteToken,
            new DocumentService.SharingOptions(request.retentionDays(), request.password(), request.oneTime(),
                request.editable()));
        return mapper.toStatusResponse(document);
    }

    @Operation(summary = "Remove or reorder pages", description = """
        The uploader sends the delete token and lists the pages of the uploaded file to keep, 1-based, in         their new order; everyone with the link then sees this version, and the original order resets it.         A visitor sends the access token of the viewer page instead and may only drop or move the pages the         link shows: on an editable link the change applies for everyone, on a view only link it goes into a         new copy of their own, returned as "fork".""")
    @PutMapping("/documents/{id}/page-order")
    public PageLayoutResponse savePageOrder(@PathVariable UUID id,
                                            @RequestHeader(value = DELETE_TOKEN_HEADER, required = false) String deleteToken,
                                            @RequestHeader(value = ACCESS_TOKEN_HEADER, required = false) String accessToken,
                                            @Valid @RequestBody PageOrderRequest request,
                                            HttpServletRequest servletRequest) {
        if (request.pages().stream().anyMatch(page -> page == null || page < 1)
            || request.pages().stream().distinct().count() != request.pages().size()) {
            throw APIException.badRequest(ErrorCode.VALIDATION);
        }

        if (deleteToken != null) {
            return toLayout(pageLayouts.save(id, deleteToken, request.pages()), null);
        }

        if (accessToken == null) {
            throw APIException.forbidden();
        }

        PageLayoutService.VisitorEdit edit = pageLayouts.saveAsVisitor(id, accessToken, request.pages(), servletRequest);
        return toLayout(edit.layout(), forkOf(edit.fork()));
    }

    @Operation(summary = "Make a copy of a link", description = """
        A visitor sends the access token of the viewer page and gets a new link of their own, with its         delete token: the same file, the given marks and, optionally, only the given pages of the uploaded         file. The viewer does this when someone marks or changes a view only link.""")
    @PostMapping("/documents/{id}/fork")
    public PageLayoutResponse fork(@PathVariable UUID id,
                                   @RequestHeader(ACCESS_TOKEN_HEADER) String accessToken,
                                   @Valid @RequestBody ForkRequest request,
                                   HttpServletRequest servletRequest) {
        if (request.pages() != null && request.pages().stream().anyMatch(page -> page == null || page < 1)) {
            throw APIException.badRequest(ErrorCode.VALIDATION);
        }

        PageLayoutService.VisitorEdit edit = pageLayouts.fork(id, accessToken, request.pages(),
            marksJson(request.marks()), servletRequest);
        return toLayout(edit.layout(), forkOf(edit.fork()));
    }

    @Operation(summary = "Replace the marks of a copy", description = """
        Owner of a copy only: send its delete token. Everyone who opens the copy sees these marks.""")
    @PutMapping("/documents/{id}/marks")
    public ResponseEntity<Void> updateMarks(@PathVariable UUID id,
                                            @RequestHeader(DELETE_TOKEN_HEADER) String deleteToken,
                                            @Valid @RequestBody MarksRequest request) {
        documentService.updateMarks(id, deleteToken, marksJson(request.marks()));
        return ResponseEntity.noContent().build();
    }

    /** The checked marks as stored; null when there are none. */
    private String marksJson(List<SharedMark> marks) {
        return marks == null || marks.isEmpty() ? null : jsonMapper.writeValueAsString(marks);
    }

    private PageLayoutResponse.Fork forkOf(DocumentService.Fork fork) {
        return fork == null ? null : new PageLayoutResponse.Fork(
            fork.document().getId(),
            properties.baseUrlNoSlash() + "/d/" + ShortID.encode(fork.document().getId()),
            fork.deleteToken(),
            fork.document().getExpiresAt(),
            fork.document().getCreatedAt());
    }

    @Operation(summary = "Bring every page back for everyone", description = "Uploader only: send the delete token.")
    @DeleteMapping("/documents/{id}/page-order")
    public PageLayoutResponse resetPageOrder(@PathVariable UUID id,
                                             @RequestHeader(DELETE_TOKEN_HEADER) String deleteToken) {
        return toLayout(pageLayouts.reset(id, deleteToken), null);
    }

    private PageLayoutResponse toLayout(PageLayoutService.Layout layout, PageLayoutResponse.Fork fork) {
        String token = tokens.issue(AccessTokenService.Purpose.FILE, layout.document().getId());
        String fileUrl = layout.document().fileUrl(token);
        return new PageLayoutResponse(layout.pages(), layout.pageCount(), fileUrl, fileUrl + "&download=true",
            token, layout.sha256(), layout.size(), fork);
    }

    @Operation(summary = "Download a copy with edited metadata")
    @PostMapping(path = "/documents/{id}/metadata", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<StreamingResponseBody> editMetadata(@PathVariable UUID id,
                                                              @RequestHeader(ACCESS_TOKEN_HEADER) String token,
                                                              @Valid @RequestBody MetadataUpdateRequest request) {
        DocumentService.StoredFile file = documentService.resolveFile(id, token);
        MetadataEditor.MetadataChanges changes = mapper.toChanges(request);
        return pdfDownload(file.downloadName(), output -> metadataEditor.writeEdited(file.path(), changes, output));
    }

    @Operation(summary = "Download a copy with pages reordered or removed")
    @PostMapping(path = "/documents/{id}/pages", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<StreamingResponseBody> rearrangePages(@PathVariable UUID id,
                                                                @RequestHeader(ACCESS_TOKEN_HEADER) String token,
                                                                @Valid @RequestBody PageOrderRequest request) {
        // Checked before streaming starts; the editor also checks against the page count.
        if (request.pages().stream().anyMatch(page -> page == null || page < 1)
            || request.pages().stream().distinct().count() != request.pages().size()) {
            throw APIException.badRequest(ErrorCode.VALIDATION);
        }

        DocumentService.StoredFile file = documentService.resolveFile(id, token);
        return pdfDownload(file.downloadName(), output -> pageEditor.writeReordered(file.path(), request.pages(), output));
    }

    @Operation(summary = "Download a copy without any metadata")
    @PostMapping(path = "/documents/{id}/metadata/strip", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<StreamingResponseBody> stripMetadata(@PathVariable UUID id,
                                                               @RequestHeader(ACCESS_TOKEN_HEADER) String token) {
        DocumentService.StoredFile file = documentService.resolveFile(id, token);
        return pdfDownload(file.downloadName(), output -> metadataEditor.writeStripped(file.path(), output));
    }

    @Operation(summary = "Download a copy with highlights, page order and metadata changes applied")
    @PostMapping(path = "/documents/{id}/export", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<StreamingResponseBody> export(@PathVariable UUID id,
                                                        @RequestHeader(ACCESS_TOKEN_HEADER) String token,
                                                        @Valid @RequestBody ExportRequest request) {
        List<Integer> pages = request.pages();

        if (pages != null && (pages.isEmpty() || pages.stream().anyMatch(page -> page == null || page < 1)
            || pages.stream().distinct().count() != pages.size())) {
            throw APIException.badRequest(ErrorCode.VALIDATION);
        }

        List<MarkPainter.Mark> marks = request.marks() == null ? List.of() : request.marks().stream()
            .map(mark -> new MarkPainter.Mark(
                mark.page(),
                MarkPainter.Style.valueOf(mark.style().toUpperCase(Locale.ROOT)),
                Color.decode(mark.color()),
                mark.rects().stream().map(rect -> new MarkPainter.Rect(rect.x(), rect.y(), rect.w(), rect.h())).toList(),
                Boolean.TRUE.equals(mark.onDark())))
            .toList();
        MetadataEditor.MetadataChanges metadata = request.metadata() == null ? null : mapper.toChanges(request.metadata());

        DocumentService.StoredFile file = documentService.resolveFile(id, token);
        documentService.registerDownload(id);
        return pdfDownload(file.downloadName(),
            output -> exporter.write(file.path(), marks, pages, metadata, Boolean.TRUE.equals(request.stripMetadata()), output));
    }

    @Operation(summary = "Report a document for abuse")
    @PostMapping("/documents/{id}/reports")
    public ResponseEntity<Void> report(@PathVariable UUID id, @Valid @RequestBody ReportRequest request,
                                       HttpServletRequest http) {
        reports.submit(id, request, http);
        return ResponseEntity.status(HttpStatus.ACCEPTED).build();
    }

    @Operation(summary = "Public counters")
    @GetMapping("/stats")
    public StatsService.PublicStats stats() {
        return stats.publicStats();
    }

    private static ResponseEntity<StreamingResponseBody> pdfDownload(String name, StreamingResponseBody body) {
        return ResponseEntity.ok()
            .contentType(MediaType.APPLICATION_PDF)
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                .filename(name, StandardCharsets.UTF_8).build().toString())
            .header(HttpHeaders.CACHE_CONTROL, "no-store")
            .body(body);
    }
}
