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
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

    Page<AuditLog> findAllByOrderByIdDesc(Pageable pageable);

    List<AuditLog> findTop6ByOrderByIdDesc();

    /**
     * The log narrowed by who did it, what they did and when, newest first. Every filter is optional.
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

    @Query("select distinct a.actor from AuditLog a order by a.actor")
    List<String> findActors();
}
