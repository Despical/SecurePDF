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

package dev.despical.securepdf.blob;

import dev.despical.securepdf.common.Hashing;
import dev.despical.securepdf.common.error.APIException;
import dev.despical.securepdf.common.error.ErrorCode;
import dev.despical.securepdf.config.AppProperties;
import dev.despical.securepdf.document.ProcessingGate;
import dev.despical.securepdf.pdf.sanitize.PDFSanitizer;
import dev.despical.securepdf.pdf.sanitize.ThreatReport;
import dev.despical.securepdf.scan.VirusScanner;
import dev.despical.securepdf.storage.StorageService;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Optional;

/**
 * Turns an uploaded file into a {@link PDFBlob}: virus scan, CDR, content
 * addressed storage. If the same original bytes were processed before and the
 * sanitized file is still on disk, the existing blob is returned immediately.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BlobProcessor {

    private final PDFBlobRepository repository;
    private final PDFSanitizer sanitizer;
    private final VirusScanner scanner;
    private final StorageService storage;
    private final ProcessingGate gate;
    private final JsonMapper jsonMapper;
    private final TransactionTemplate transactions;
    private final AppProperties properties;
    private final MeterRegistry meterRegistry;

    /**
     * @param originalSha256 hash of {@code upload}
     * @param upload         temporary file holding the original bytes, deleted
     *                       by the caller afterwards
     * @return the blob and whether it was reused
     */
    public Outcome process(String originalSha256, Path upload, int maxPages) {
        Optional<PDFBlob> existing = repository.findById(originalSha256);

        if (existing.isPresent() && existing.get().isFilePresent()
            && storage.exists(existing.get().getStorageKey())) {
            PDFBlob blob = existing.get();
            touch(blob);
            meterRegistry.counter("securepdf.uploads", "result", "deduplicated").increment();
            return new Outcome(blob, true);
        }

        PDFBlob blob = gate.run(() -> createBlob(originalSha256, upload, maxPages, existing.orElse(null)));
        meterRegistry.counter("securepdf.uploads", "result", "processed").increment();
        meterRegistry.counter("securepdf.threats", "level", blob.getRiskLevel().name()).increment();
        return new Outcome(blob, false);
    }

    private PDFBlob createBlob(String originalSha256, Path upload, int maxPages, PDFBlob previous)
        throws IOException {
        Timer.Sample sample = Timer.start(meterRegistry);
        long started = System.nanoTime();

        String engine = scan(upload);
        Path sanitized = storage.createTempFile(".pdf");

        try {
            PDFSanitizer.Result result = sanitizer.sanitize(upload, sanitized, maxPages);
            ThreatReport report = result.toReport(engine);
            String sanitizedSha = sha256(sanitized);
            // Keyed by the original hash: two different uploads may sanitize to identical bytes,
            // and purging one of them must never remove the file of the other.
            String key = StorageService.keyFor(originalSha256);
            long sanitizedSize = Files.size(sanitized);

            storage.store(key, sanitized);

            Instant now = Instant.now();
            PDFBlob blob = previous == null ? new PDFBlob() : previous;
            blob.setFresh(previous == null);
            blob.setOriginalSha256(originalSha256);
            blob.setSanitizedSha256(sanitizedSha);
            blob.setStorageKey(key);
            blob.setOriginalSize(Files.size(upload));
            blob.setSanitizedSize(sanitizedSize);
            blob.setPageCount(result.metadata().pageCount());
            blob.setPdfVersion(result.metadata().pdfVersion());
            blob.setRiskLevel(report.level());
            blob.setRiskScore(report.score());
            blob.setRemovedCount(report.removedCount());
            blob.setThreatReport(jsonMapper.writeValueAsString(report));
            blob.setMetadata(jsonMapper.writeValueAsString(result.metadata()));
            blob.setScanEngine(engine);
            blob.setProcessingMillis((System.nanoTime() - started) / 1_000_000);
            blob.setFilePresent(true);
            blob.setPurgedAt(null);
            blob.setLastUsedAt(now);

            if (blob.getCreatedAt() == null) {
                blob.setCreatedAt(now);
            }

            sample.stop(meterRegistry.timer("securepdf.processing", "level", report.level().name()));
            return save(blob);
        } finally {
            Files.deleteIfExists(sanitized);
        }
    }

    /**
     * Two uploads of the same new file may race. The loser simply adopts the
     * row the winner inserted, the stored file is identical by construction.
     */
    private PDFBlob save(PDFBlob blob) {
        try {
            return transactions.execute(_ -> repository.save(blob));
        } catch (DataIntegrityViolationException exception) {
            return repository.findById(blob.getOriginalSha256()).orElseThrow(() -> exception);
        }
    }

    private String scan(Path upload) {
        try {
            VirusScanner.ScanResult result = scanner.scan(upload);

            if (!result.clean()) {
                log.warn("Rejected upload, antivirus signature {}", result.signature());
                meterRegistry.counter("securepdf.uploads", "result", "malware").increment();
                throw new APIException(HttpStatus.UNPROCESSABLE_CONTENT, ErrorCode.MALWARE_DETECTED,
                    result.signature());
            }

            return scanner.engine();
        } catch (VirusScanner.ScannerUnavailableException exception) {
            if (properties.clamav().failOpen()) {
                log.warn("Antivirus unavailable, continuing without scan: {}", exception.getMessage());
                return null;
            }

            log.error("Antivirus unavailable, rejecting upload", exception);
            throw new APIException(HttpStatus.SERVICE_UNAVAILABLE, ErrorCode.SCAN_UNAVAILABLE);
        }
    }

    private void touch(PDFBlob blob) {
        transactions.executeWithoutResult(_ -> repository.findById(blob.getOriginalSha256())
            .ifPresent(loaded -> loaded.setLastUsedAt(Instant.now())));
    }

    /**
     * Streams {@code input} into {@code target} while hashing it.
     *
     * @return hex SHA-256 of the copied bytes
     */
    public static String copyAndHash(InputStream input, Path target) throws IOException {
        MessageDigest digest = Hashing.sha256Digest();

        try (DigestInputStream hashing = new DigestInputStream(input, digest)) {
            Files.copy(hashing, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }

        return Hashing.hex(digest.digest());
    }

    private static String sha256(Path file) {
        try (InputStream input = Files.newInputStream(file)) {
            MessageDigest digest = Hashing.sha256Digest();
            byte[] buffer = new byte[64 * 1024];
            int read;

            while ((read = input.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }

            return Hashing.hex(digest.digest());
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * @param blob         the processed or reused blob
     * @param deduplicated true when no processing was necessary
     */
    public record Outcome(PDFBlob blob, boolean deduplicated) {
    }
}
