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

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;

/**
 * Stores what is known about each distinct uploaded file: its fingerprint, the rebuilt copy, the scan result and
 * whether the rebuilt file is still on disk.
 *
 * A blob is keyed by the fingerprint of the uploaded bytes, so the same file uploaded twice is scanned and stored
 * once and every link to it shares the blob. The figures here also feed the admin dashboard.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
public interface PDFBlobRepository extends JpaRepository<PDFBlob, String> {

    /**
     * Blobs whose file is still on disk but that no live link uses any more, so the file can be deleted.
     *
     * @param before only blobs last used before this moment, so a file that is being uploaded again right now is
     *               not taken away
     * @return the blobs whose files can go
     */
    @Query("""
        select b from PDFBlob b
        where b.filePresent = true
          and b.lastUsedAt < :before
          and not exists (
              select 1 from Document d
              where d.blobSha256 = b.originalSha256
                and d.status in (dev.despical.securepdf.document.DocumentStatus.ACTIVE,
                                 dev.despical.securepdf.document.DocumentStatus.CONSUMED)
          )
        """)
    List<PDFBlob> findOrphaned(Instant before);

    /**
     * How much the rebuilt files on disk take up.
     *
     * @return the total size in bytes, 0 when nothing is stored
     */
    @Query("select coalesce(sum(b.sanitizedSize), 0) from PDFBlob b where b.filePresent = true")
    long sumStoredBytes();

    /**
     * How many risky parts (scripts, attachments, open actions and so on) were taken out of uploads so far.
     *
     * @return the total over every blob ever stored
     */
    @Query("select coalesce(sum(b.removedCount), 0) from PDFBlob b")
    long sumRemovedThreats();

    /**
     * How many blobs ended up at each risk level, for the dashboard's breakdown.
     *
     * @return one {@code [RiskLevel, Long]} row per level that occurs
     */
    @Query("select b.riskLevel, count(b) from PDFBlob b group by b.riskLevel")
    List<Object[]> countByRiskLevel();

    /**
     * How long checking and rebuilding a file took on average.
     *
     * @param since only files processed after this moment
     * @return the average in milliseconds, 0 when nothing was processed
     */
    @Query("select coalesce(avg(b.processingMillis), 0) from PDFBlob b where b.createdAt > :since")
    double averageProcessingMillis(Instant since);
}
