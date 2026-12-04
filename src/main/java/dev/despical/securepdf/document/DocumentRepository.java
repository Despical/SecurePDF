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

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
public interface DocumentRepository extends JpaRepository<Document, UUID> {

    @EntityGraph(attributePaths = "blob")
    Optional<Document> findWithBlobById(UUID id);

    @Query("select d.id from Document d where d.status in :statuses and d.expiresAt < :now")
    List<UUID> findExpiredIds(List<DocumentStatus> statuses, Instant now, Pageable pageable);

    @Modifying
    @Query("""
        update Document d set d.status = dev.despical.securepdf.document.DocumentStatus.EXPIRED, d.closedAt = :now
        where d.id in :ids and d.status in (dev.despical.securepdf.document.DocumentStatus.ACTIVE,
                                            dev.despical.securepdf.document.DocumentStatus.CONSUMED)
        """)
    int expire(List<UUID> ids, Instant now);

    @Modifying
    @Query("update Document d set d.viewCount = d.viewCount + 1, d.lastViewedAt = :now where d.id = :id")
    void incrementViews(UUID id, Instant now);

    @Modifying
    @Query("update Document d set d.downloadCount = d.downloadCount + 1 where d.id = :id")
    void incrementDownloads(UUID id);

    /** Closed links that still have an edited page file on disk. */
    @Query("select d from Document d where d.pageFileSha256 is not null and d.status not in :live")
    List<Document> findClosedWithPageFile(List<DocumentStatus> live);

    long countByStatus(DocumentStatus status);

    long countByCreatedAtAfter(Instant since);

    @Query("select coalesce(sum(d.viewCount), 0) from Document d")
    long sumViews();

    @EntityGraph(attributePaths = "blob")
    @Query("""
        select d from Document d
        where (:status is null or d.status = :status)
          and (:query is null
               or lower(d.originalFilename) like lower(concat('%', cast(:query as string), '%'))
               or cast(d.id as string) like concat(lower(cast(:query as string)), '%')
               or d.blobSha256 = :query)
        """)
    Page<Document> search(DocumentStatus status, String query, Pageable pageable);

    @EntityGraph(attributePaths = "blob")
    List<Document> findTop8ByOrderByCreatedAtDesc();

    List<Document> findByBlobSha256AndStatusIn(String blobSha256, List<DocumentStatus> statuses);

    /**
     * Documents whose uploaded file or rebuilt copy has one of the given fingerprints, newest first.
     */
    @EntityGraph(attributePaths = "blob")
    @Query("""
        select d from Document d
        where d.blobSha256 in :hashes or d.blob.sanitizedSha256 in :hashes
        order by d.createdAt desc
        """)
    List<Document> findByAnyHash(Collection<String> hashes);

    @Query(value = """
        select cast(date_trunc('day', created_at at time zone 'UTC') as date) as day, count(*) as total
        from document
        where created_at >= :since
        group by day
        order by day
        """, nativeQuery = true)
    List<Object[]> countPerDay(Instant since);
}
