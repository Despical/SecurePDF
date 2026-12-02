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

package dev.despical.securepdf.stats;

import dev.despical.securepdf.blob.PdfBlobRepository;
import dev.despical.securepdf.document.DocumentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;

/**
 * Public counters shown on the home page. Cached for a few minutes because
 * they are aggregates over whole tables.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Service
@RequiredArgsConstructor
public class StatsService {

    private static final Duration TTL = Duration.ofMinutes(5);

    private final DocumentRepository documents;
    private final PdfBlobRepository blobs;

    private volatile Snapshot snapshot;

    public PublicStats publicStats() {
        Snapshot local = snapshot;

        if (local == null || local.at().plus(TTL).isBefore(Instant.now())) {
            local = new Snapshot(new PublicStats(documents.count(), blobs.sumRemovedThreats(), documents.sumViews()),
                Instant.now());
            snapshot = local;
        }

        return local.stats();
    }

    public void invalidate() {
        snapshot = null;
    }

    public record PublicStats(long documents, long threatsRemoved, long views) {
    }

    private record Snapshot(PublicStats stats, Instant at) {
    }
}
