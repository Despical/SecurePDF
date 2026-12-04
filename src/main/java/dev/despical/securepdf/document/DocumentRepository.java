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
 * Stores the share links. A document is one link to a blob: its own expiry, password, one-time setting, page
 * changes and counters, while the file itself lives in the blob and may be shared by many links.
 *
 * Counters are changed with single update statements instead of loading and saving the document, so two visitors
 * opening a link at the same moment both get counted.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
public interface DocumentRepository extends JpaRepository<Document, UUID> {

    /**
     * A document together with its blob, in one query, for pages that show both.
     *
     * @param id the document's id
     * @return the document, or empty when there is none
     */
    @EntityGraph(attributePaths = "blob")
    Optional<Document> findWithBlobById(UUID id);

    /**
     * Links that are past their expiry but not closed yet, a batch at a time, for the retention job.
     *
     * @param statuses the states that count as still open
     * @param now      the moment to compare the expiry with
     * @param pageable how many to return
     * @return the ids of the expired links
     */
    @Query("select d.id from Document d where d.status in :statuses and d.expiresAt < :now")
    List<UUID> findExpiredIds(List<DocumentStatus> statuses, Instant now, Pageable pageable);

    /**
     * Closes the given links as expired. A link that was closed some other way in the meantime is left as it is.
     *
     * @param ids the links to close
     * @param now the moment they closed
     * @return how many were closed
     */
    @Modifying
    @Query("""
        update Document d set d.status = dev.despical.securepdf.document.DocumentStatus.EXPIRED, d.closedAt = :now
        where d.id in :ids and d.status in (dev.despical.securepdf.document.DocumentStatus.ACTIVE,
                                            dev.despical.securepdf.document.DocumentStatus.CONSUMED)
        """)
    int expire(List<UUID> ids, Instant now);

    /**
     * Counts one more opening of a link and remembers when it happened.
     *
     * @param id  the document's id
     * @param now the moment it was opened
     */
    @Modifying
    @Query("update Document d set d.viewCount = d.viewCount + 1, d.lastViewedAt = :now where d.id = :id")
    void incrementViews(UUID id, Instant now);

    /**
     * Counts one more download of a link's file.
     *
     * @param id the document's id
     */
    @Modifying
    @Query("update Document d set d.downloadCount = d.downloadCount + 1 where d.id = :id")
    void incrementDownloads(UUID id);

    /**
     * Closed links that still have an edited page file on disk, so the retention job can delete those files.
     *
     * @param live the states that count as open
     * @return the closed documents with a page file
     */
    @Query("select d from Document d where d.pageFileSha256 is not null and d.status not in :live")
    List<Document> findClosedWithPageFile(List<DocumentStatus> live);

    /**
     * How many links are in a state, for the dashboard.
     *
     * @param status the state
     * @return the count
     */
    long countByStatus(DocumentStatus status);

    /**
     * How many links were made recently, for the dashboard.
     *
     * @param since the start of the period
     * @return the count
     */
    long countByCreatedAtAfter(Instant since);

    /**
     * How many times links were opened, all links together.
     *
     * @return the total, 0 when there are no links
     */
    @Query("select coalesce(sum(d.viewCount), 0) from Document d")
    long sumViews();

    /**
     * The admin documents table: optionally only one state, and optionally only links whose file name contains the
     * query, whose id starts with it or whose uploaded file has it as its fingerprint.
     *
     * @param status   the state to show, {@code null} for every state
     * @param query    the search text, {@code null} for no search
     * @param pageable which page, how many and in what order
     * @return the matching documents on that page, with their blobs
     */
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

    /**
     * The latest links, for the dashboard.
     *
     * @return at most eight documents, newest first, with their blobs
     */
    @EntityGraph(attributePaths = "blob")
    List<Document> findTop8ByOrderByCreatedAtDesc();

    /**
     * Every link to the same uploaded file in the given states, e.g. the open ones to close when the file is blocked.
     *
     * @param blobSha256 the uploaded file's fingerprint
     * @param statuses   the states to include
     * @return the matching documents
     */
    List<Document> findByBlobSha256AndStatusIn(String blobSha256, List<DocumentStatus> statuses);

    /**
     * Documents whose uploaded file or rebuilt copy has one of the given fingerprints, newest first. Used to show
     * which links a blocked fingerprint affects.
     *
     * @param hashes lower case SHA-256 fingerprints
     * @return the matching documents, with their blobs
     */
    @EntityGraph(attributePaths = "blob")
    @Query("""
        select d from Document d
        where d.blobSha256 in :hashes or d.blob.sanitizedSha256 in :hashes
        order by d.createdAt desc
        """)
    List<Document> findByAnyHash(Collection<String> hashes);

    /**
     * How many links were made on each day, in UTC, for the dashboard chart. Days without any are left out.
     *
     * @param since the first moment to count
     * @return one {@code [java.sql.Date, Long]} row per day, oldest first
     */
    @Query(value = """
        select cast(date_trunc('day', created_at at time zone 'UTC') as date) as day, count(*) as total
        from document
        where created_at >= :since
        group by day
        order by day
        """, nativeQuery = true)
    List<Object[]> countPerDay(Instant since);
}
