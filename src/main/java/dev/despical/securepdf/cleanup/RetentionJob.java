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

package dev.despical.securepdf.cleanup;

import dev.despical.securepdf.blob.PdfBlob;
import dev.despical.securepdf.blob.PdfBlobRepository;
import dev.despical.securepdf.document.Document;
import dev.despical.securepdf.document.DocumentRepository;
import dev.despical.securepdf.document.DocumentStatus;
import dev.despical.securepdf.document.PageLayoutService;
import dev.despical.securepdf.storage.StorageService;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Enforces retention. Runs on every instance but ShedLock guarantees a single
 * active executor at a time.
 *
 * <ol>
 *   <li>Live documents past their expiry are switched to {@code EXPIRED}. The
 *       row and its UUID stay forever.</li>
 *   <li>Blobs no live document points to are deleted from disk. Their analysis
 *       is kept so statistics and the blocklist keep working.</li>
 *   <li>Page edits of links that are no longer live are deleted from disk.</li>
 * </ol>
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RetentionJob {

    private static final int BATCH = 500;
    private static final Duration ORPHAN_GRACE = Duration.ofMinutes(10);

    private final DocumentRepository documents;
    private final PdfBlobRepository blobs;
    private final PageLayoutService pageLayouts;
    private final StorageService storage;
    private final TransactionTemplate transactions;
    private final MeterRegistry meterRegistry;

    @Scheduled(cron = "${securepdf.retention.cron:0 */5 * * * *}")
    @SchedulerLock(name = "retention", lockAtMostFor = "PT10M", lockAtLeastFor = "PT30S")
    public void run() {
        Result result = runOnce();

        if (result.expired() > 0 || result.purged() > 0) {
            log.info("Retention: {} documents expired, {} files purged", result.expired(), result.purged());
        }
    }

    /**
     * Executes one full pass. Public so tests and the admin panel can trigger it.
     */
    public Result runOnce() {
        int expired = expireDocuments();
        int purged = purgeOrphans() + purgePageFiles();
        meterRegistry.counter("securepdf.retention.expired").increment(expired);
        meterRegistry.counter("securepdf.retention.purged").increment(purged);
        return new Result(expired, purged);
    }

    private int expireDocuments() {
        int total = 0;

        while (true) {
            Instant now = Instant.now();
            Integer changed = transactions.execute(status -> {
                List<UUID> ids = documents.findExpiredIds(List.of(DocumentStatus.ACTIVE, DocumentStatus.CONSUMED),
                    now, PageRequest.of(0, BATCH));
                return ids.isEmpty() ? 0 : documents.expire(ids, now);
            });

            int count = changed == null ? 0 : changed;
            total += count;

            if (count < BATCH) {
                return total;
            }
        }
    }

    private int purgeOrphans() {
        List<PdfBlob> orphans = blobs.findOrphaned(Instant.now().minus(ORPHAN_GRACE));
        int purged = 0;

        for (PdfBlob blob : orphans) {
            try {
                storage.delete(blob.getStorageKey());
            } catch (IOException exception) {
                log.warn("Could not delete {}", blob.getStorageKey(), exception);
                continue;
            }

            transactions.executeWithoutResult(status -> blobs.findById(blob.getOriginalSha256()).ifPresent(managed -> {
                managed.setFilePresent(false);
                managed.setPurgedAt(Instant.now());
            }));
            purged++;
        }

        return purged;
    }

    private int purgePageFiles() {
        List<Document> closed = documents.findClosedWithPageFile(List.of(DocumentStatus.ACTIVE, DocumentStatus.CONSUMED));

        for (Document document : closed) {
            transactions.executeWithoutResult(status -> documents.findById(document.getId()).ifPresent(pageLayouts::discard));
        }

        return closed.size();
    }

    public record Result(int expired, int purged) {
    }
}
