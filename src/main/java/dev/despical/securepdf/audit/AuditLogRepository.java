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

package dev.despical.securepdf.audit;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;

/**
 * Reads and writes the audit log: one entry for each change an admin made, such as removing a document, blocking
 * a file or changing a setting.
 *
 * Entries are only ever added, never changed or deleted, and the id grows with every entry, so ordering by id is
 * ordering by time.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

    /**
     * The whole log, newest first, one page at a time.
     *
     * @param pageable which page and how many entries on it
     * @return the entries on that page
     */
    Page<AuditLog> findAllByOrderByIdDesc(Pageable pageable);

    /**
     * The latest entries, for the recent activity card on the dashboard.
     *
     * @return at most six entries, newest first
     */
    List<AuditLog> findTop6ByOrderByIdDesc();

    /**
     * The log narrowed by who did it, what they did and when, newest first. Every filter is optional: pass
     * {@code null} to leave it out.
     *
     * @param actor    the admin's username, exactly as stored
     * @param action   the kind of change
     * @param from     the first moment to include
     * @param to       the first moment to leave out, so a whole day is {@code [day, day + 1)}
     * @param pageable which page and how many entries on it
     * @return the matching entries on that page
     */
    @Query("""
        select a from AuditLog a
        where (cast(:actor as string) is null or a.actor = :actor)
          and (:action is null or a.action = :action)
          and (cast(:from as timestamp) is null or a.createdAt >= :from)
          and (cast(:to as timestamp) is null or a.createdAt < :to)
        order by a.id desc
        """)
    Page<AuditLog> search(String actor, AuditAction action, Instant from, Instant to, Pageable pageable);

    /**
     * Every name that appears in the log, for the filter's list of admins. Includes admins that were disabled since.
     *
     * @return the distinct usernames, sorted
     */
    @Query("select distinct a.actor from AuditLog a order by a.actor")
    List<String> findActors();
}
