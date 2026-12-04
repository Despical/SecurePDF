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

package dev.despical.securepdf.document;

import java.util.Locale;

import dev.despical.securepdf.blob.BlobProcessor;
import dev.despical.securepdf.blob.PDFBlob;
import dev.despical.securepdf.blocklist.BlockedHashRepository;
import dev.despical.securepdf.common.ClientIP;
import dev.despical.securepdf.common.Hashing;
import dev.despical.securepdf.common.error.APIException;
import dev.despical.securepdf.common.error.ErrorCode;
import dev.despical.securepdf.config.AppProperties;
import dev.despical.securepdf.pdf.edit.PDFMetadata;
import dev.despical.securepdf.pdf.sanitize.ThreatReport;
import dev.despical.securepdf.report.AbuseReportRepository;
import dev.despical.securepdf.settings.RuntimeSettings;
import dev.despical.securepdf.settings.SettingsService;
import dev.despical.securepdf.storage.StorageService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Use cases around share links: upload, open, unlock, delete.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentService {

    /**
     * The resolution a report gets when the moderators took the document down over it.
     */
    private static final String REPORT_REMOVED = "REMOVED";

    private static final int FILENAME_LIMIT = 200;

    private final DocumentRepository documents;
    private final BlockedHashRepository blocklist;
    private final BlobProcessor blobProcessor;
    private final StorageService storage;
    private final SettingsService settings;
    private final PasswordEncoder passwordEncoder;
    private final AccessTokenService tokens;
    private final JsonMapper jsonMapper;
    private final AppProperties properties;
    private final ViewLog viewLog;
    private final AbuseReportRepository reports;

    // ---------------------------------------------------------------------
    // Upload
    // ---------------------------------------------------------------------

    public UploadResult upload(MultipartFile file, UploadOptions options, HttpServletRequest request) {
        RuntimeSettings current = settings.current();

        if (!current.uploadsEnabled()) {
            throw new APIException(HttpStatus.SERVICE_UNAVAILABLE, ErrorCode.UPLOADS_DISABLED);
        }

        if (file == null || file.isEmpty()) {
            throw APIException.badRequest(ErrorCode.EMPTY_FILE);
        }

        if (file.getSize() > current.maxFileSizeBytes()) {
            throw new APIException(HttpStatus.CONTENT_TOO_LARGE, ErrorCode.FILE_TOO_LARGE, current.maxFileSizeMb());
        }

        int retention = options.retentionDays() == null ? current.defaultRetentionDays() : options.retentionDays();

        if (retention < 1 || retention > current.maxRetentionDays()) {
            throw APIException.badRequest(ErrorCode.INVALID_RETENTION, current.maxRetentionDays());
        }

        Path upload = null;

        try {
            upload = storage.createTempFile(".upload");
            String sha256;

            try (InputStream input = file.getInputStream()) {
                sha256 = BlobProcessor.copyAndHash(input, upload);
            }

            if (Files.size(upload) > current.maxFileSizeBytes()) {
                throw new APIException(HttpStatus.CONTENT_TOO_LARGE, ErrorCode.FILE_TOO_LARGE,
                    current.maxFileSizeMb());
            }

            if (!looksLikePdf(upload)) {
                throw new APIException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, ErrorCode.NOT_A_PDF);
            }

            if (blocklist.existsById(sha256)) {
                throw new APIException(HttpStatus.UNAVAILABLE_FOR_LEGAL_REASONS, ErrorCode.BLOCKED_CONTENT);
            }

            BlobProcessor.Outcome outcome = blobProcessor.process(sha256, upload, current.maxPages());
            String deleteToken = Hashing.randomToken(24);
            Document document = createDocument(outcome.blob(), file.getOriginalFilename(), options, retention,
                deleteToken, request);

            return new UploadResult(document, outcome.blob(), deleteToken, outcome.deduplicated());
        } catch (IOException exception) {
            log.error("Could not buffer upload", exception);
            throw new APIException(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL);
        } finally {
            if (upload != null) {
                try {
                    Files.deleteIfExists(upload);
                } catch (IOException ignored) {
                    // temp directory is swept on startup
                }
            }
        }
    }

    private Document createDocument(
        PDFBlob blob,
        String filename,
        UploadOptions options,
        int retentionDays,
        String deleteToken,
        HttpServletRequest request
    ) {
        Instant now = Instant.now();
        Document document = new Document();
        document.setBlobSha256(blob.getOriginalSha256());
        document.setOriginalFilename(cleanFilename(filename));
        document.setStatus(DocumentStatus.ACTIVE);
        document.setOneTime(options.oneTime());
        document.setDeleteTokenHash(Hashing.sha256Hex(deleteToken));
        document.setUploaderHash(ClientIP.hashed(request, properties.security().linkSecret()));
        document.setCreatedAt(now);
        document.setExpiresAt(now.plus(Duration.ofDays(retentionDays)));

        if (options.password() != null && !options.password().isBlank()) {
            document.setPasswordHash(passwordEncoder.encode(options.password()));
        }

        return documents.save(document);
    }

    // ---------------------------------------------------------------------
    // Viewing
    // ---------------------------------------------------------------------

    /**
     * Loads a document for its viewer page. Unknown, deleted and quietly removed documents answer 404,
     * removed ones whose file is blocked 403, ones removed over a report 451, and expired or used up
     * links 410.
     */
    @Transactional(readOnly = true)
    public Document requireLive(UUID id) {
        Document document = documents.findWithBlobById(id).orElseThrow(APIException::notFound);

        switch (document.getStatus()) {
            case REMOVED -> throw whyRemoved(document);
            case DELETED -> throw APIException.notFound();
            default -> {
            }
        }

        if (document.getStatus() != DocumentStatus.ACTIVE || document.getExpiresAt().isBefore(Instant.now())) {
            throw APIException.gone();
        }

        return document;
    }

    private APIException whyRemoved(Document document) {
        if (reports.existsByDocumentIdAndResolution(document.getId(), REPORT_REMOVED)) {
            return new APIException(HttpStatus.UNAVAILABLE_FOR_LEGAL_REASONS, ErrorCode.REMOVED_FOR_VIOLATION);
        }

        PDFBlob blob = document.getBlob();
        List<String> hashes = blob.getSanitizedSha256() == null
            ? List.of(blob.getOriginalSha256())
            : List.of(blob.getOriginalSha256(), blob.getSanitizedSha256());

        if (!blocklist.findBlocked(hashes).isEmpty()) {
            return new APIException(HttpStatus.FORBIDDEN, ErrorCode.DOCUMENT_BLOCKED);
        }

        return APIException.notFound();
    }

    public boolean checkPassword(Document document, String password) {
        return document.isPasswordProtected() && password != null
            && passwordEncoder.matches(password, document.getPasswordHash());
    }

    /**
     * Records a view and, for one time links, burns the link. The viewer keeps
     * file access for the lifetime of the file token issued with this view.
     */
    @Transactional
    public void registerView(Document document, ViewLog.Device device) {
        Instant now = Instant.now();
        documents.incrementViews(document.getId(), now);
        viewLog.record(document.getId(), now, device);

        if (document.isOneTime()) {
            Document managed = documents.findById(document.getId()).orElseThrow(APIException::notFound);

            if (managed.getStatus() != DocumentStatus.ACTIVE) {
                throw APIException.gone();
            }

            managed.setStatus(DocumentStatus.CONSUMED);
            Instant graceEnd = now.plus(tokens.fileTtl());

            if (graceEnd.isBefore(managed.getExpiresAt())) {
                managed.setExpiresAt(graceEnd);
            }
        }
    }

    /**
     * Resolves the sanitized file of a document after validating the file
     * token handed out by the viewer page.
     */
    @Transactional(readOnly = true)
    public StoredFile resolveFile(UUID id, String token) {
        return resolveFile(id, token, null);
    }

    /**
     * Like {@link #resolveFile(UUID, String)}, but with the uploader's delete
     * token it serves the uploaded file with every page, even after the
     * uploader removed or moved pages. The page rail needs it to show the
     * removed pages so they can be brought back one by one.
     */
    @Transactional(readOnly = true)
    public StoredFile resolveFile(UUID id, String token, String originalFor) {
        if (!tokens.verify(AccessTokenService.Purpose.FILE, id, token)) {
            throw APIException.forbidden();
        }

        if (originalFor != null && requireUploader(id, originalFor).getBasePages() != null) {
            // A copy never hands out the pages its original had removed.
            throw APIException.forbidden();
        }

        Document document = documents.findWithBlobById(id).orElseThrow(APIException::notFound);

        if (!document.getStatus().isLive() || !document.getBlob().isFilePresent()) {
            throw APIException.gone();
        }

        PDFBlob blob = document.getBlob();

        // The uploader's page order, when there is one, is what everyone sees.
        if (document.hasPageEdits() && originalFor == null) {
            String key = document.pageFileKey();
            return new StoredFile(key, storage.resolve(key), document.getPageFileSize(),
                downloadName(document.getOriginalFilename()), document.getPageFileSha256());
        }

        return new StoredFile(blob.getStorageKey(), storage.resolve(blob.getStorageKey()), blob.getSanitizedSize(),
            downloadName(document.getOriginalFilename()), blob.getSanitizedSha256());
    }

    /**
     * The link's latest views, for its uploader only.
     */
    @Transactional(readOnly = true)
    public Stats stats(UUID id, String deleteToken) {
        Document document = requireUploader(id, deleteToken);
        return new Stats(document.getViewCount(), document.getDownloadCount(), document.getLastViewedAt(),
            viewLog.devices(id));
    }

    /**
     * Counts a download of the file, plain or edited.
     */
    @Transactional
    public void registerDownload(UUID id) {
        documents.incrementDownloads(id);
    }

    public record Stats(long views, long downloads, Instant lastViewedAt, Map<ViewLog.Device, Long> devices) {
    }

    @Transactional
    public void deleteByUploader(UUID id, String deleteToken) {
        requireUploader(id, deleteToken).close(DocumentStatus.DELETED, Instant.now());
    }

    /**
     * Changes how a link is shared after the upload. Only the uploader, who
     * holds the delete token, can do this.
     */
    @Transactional
    public Document updateSharing(UUID id, String deleteToken, SharingOptions options) {
        Document document = requireUploader(id, deleteToken);

        if (options.retentionDays() != null) {
            int max = settings.current().maxRetentionDays();

            if (options.retentionDays() < 1 || options.retentionDays() > max) {
                throw APIException.badRequest(ErrorCode.INVALID_RETENTION, max);
            }

            document.setExpiresAt(document.getCreatedAt().plus(Duration.ofDays(options.retentionDays())));
        }

        if (options.password() != null) {
            document.setPasswordHash(options.password().isBlank() ? null : passwordEncoder.encode(options.password()));
        }

        if (options.oneTime() != null) {
            document.setOneTime(options.oneTime());
        }

        if (options.editable() != null) {
            document.setEditable(options.editable());
        }

        return document;
    }

    /**
     * Loads a live document and checks the delete token, which only the
     * uploader holds.
     */
    Document requireUploader(UUID id, String deleteToken) {
        Document document = documents.findById(id).orElseThrow(APIException::notFound);

        if (!document.getStatus().isLive()) {
            throw APIException.gone();
        }

        if (deleteToken == null || !Hashing.constantTimeEquals(document.getDeleteTokenHash(),
            Hashing.sha256Hex(deleteToken))) {
            throw new APIException(HttpStatus.FORBIDDEN, ErrorCode.INVALID_TOKEN);
        }

        return document;
    }

    public ThreatReport report(PDFBlob blob) {
        return jsonMapper.readValue(blob.getThreatReport(), ThreatReport.class);
    }

    public PDFMetadata metadata(PDFBlob blob) {
        return jsonMapper.readValue(blob.getMetadata(), PDFMetadata.class);
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    private static boolean looksLikePdf(Path file) throws IOException {
        byte[] head = new byte[1024];
        int read;

        try (InputStream input = Files.newInputStream(file)) {
            read = input.readNBytes(head, 0, head.length);
        }

        return new String(head, 0, read, StandardCharsets.ISO_8859_1).contains("%PDF-");
    }

    static String cleanFilename(String filename) {
        if (filename == null || filename.isBlank()) {
            return "document.pdf";
        }

        String name = filename.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1);
        name = name.replaceAll("[\\p{Cntrl}\"<>|*?:]", "_").strip();

        if (name.isEmpty()) {
            return "document.pdf";
        }

        return name.length() > FILENAME_LIMIT ? name.substring(0, FILENAME_LIMIT) : name;
    }

    static String downloadName(String filename) {
        String name = cleanFilename(filename);
        return name.toLowerCase(Locale.ROOT).endsWith(".pdf") ? name : name + ".pdf";
    }

    /**
     * Options chosen on the upload form.
     */
    public record UploadOptions(Integer retentionDays, String password, boolean oneTime) {
    }

    public record SharingOptions(Integer retentionDays, String password, Boolean oneTime, Boolean editable) {
    }

    /**
     * @param deleteToken plain delete token, returned exactly once
     */
    /**
     * A visitor's own copy of a view only link: the same file, a new link and delete token, no password,
     * kept for the default retention. The pages are set by the caller.
     */
    @Transactional
    public Fork fork(Document original, HttpServletRequest request) {
        String deleteToken = Hashing.randomToken(24);
        Document copy = createDocument(original.getBlob(), original.getOriginalFilename(),
            new UploadOptions(null, null, false), settings.current().defaultRetentionDays(), deleteToken, request);
        copy.setForkedFrom(original.getId());
        copy.setBlob(original.getBlob());
        copy.setBasePages(original.shownPages().stream().map(String::valueOf)
            .collect(java.util.stream.Collectors.joining(",")));
        return new Fork(copy, deleteToken);
    }

    /**
     * Replaces the marks of a copy. Only copies keep marks on the server; other links keep them in each
     * visitor's browser.
     */
    @Transactional
    public void updateMarks(UUID id, String deleteToken, String marksJson) {
        Document document = requireUploader(id, deleteToken);

        if (document.getBasePages() == null) {
            throw APIException.forbidden();
        }

        document.setMarks(marksJson);
    }

    /**
     * Checks the access token a viewer page hands out, so only someone who opened the link (and its
     * password, if any) can change it or copy it.
     */
    @Transactional(readOnly = true)
    public Document requireVisitor(UUID id, String accessToken) {
        if (!tokens.verify(AccessTokenService.Purpose.FILE, id, accessToken)) {
            throw APIException.forbidden();
        }

        Document document = requireLive(id);

        // A one-time link is burnt by its first visit; copying it would keep it alive.
        if (document.isOneTime()) {
            throw APIException.forbidden();
        }

        return document;
    }

    /**
     * @param deleteToken plain delete token of the copy, returned exactly once
     */
    public record Fork(Document document, String deleteToken) {
    }

    public record UploadResult(Document document, PDFBlob blob, String deleteToken, boolean deduplicated) {
    }

    public record StoredFile(String storageKey, Path path, long size, String downloadName, String sha256) {
    }
}
