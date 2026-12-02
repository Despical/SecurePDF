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
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
public interface PdfBlobRepository extends JpaRepository<PdfBlob, String> {

    /**
     * Blobs whose file is still on disk but no longer referenced by any live
     * document. Candidates for purging.
     */
    @Query("""
        select b from PdfBlob b
        where b.filePresent = true
          and b.lastUsedAt < :before
          and not exists (
              select 1 from Document d
              where d.blobSha256 = b.originalSha256
                and d.status in (dev.despical.securepdf.document.DocumentStatus.ACTIVE,
                                 dev.despical.securepdf.document.DocumentStatus.CONSUMED)
          )
        """)
    List<PdfBlob> findOrphaned(Instant before);

    @Query("select coalesce(sum(b.sanitizedSize), 0) from PdfBlob b where b.filePresent = true")
    long sumStoredBytes();

    @Query("select coalesce(sum(b.removedCount), 0) from PdfBlob b")
    long sumRemovedThreats();

    @Query("select b.riskLevel, count(b) from PdfBlob b group by b.riskLevel")
    List<Object[]> countByRiskLevel();

    @Query("select coalesce(avg(b.processingMillis), 0) from PdfBlob b where b.createdAt > :since")
    double averageProcessingMillis(Instant since);
}
