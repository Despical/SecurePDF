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

package dev.despical.securepdf.report;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.UUID;

/**
 * Stores visitors' reports about links that break the rules.
 *
 * A report is kept after it is handled, with who handled it and how, so a link removed because of a report can
 * later say so to the people who open it.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
public interface AbuseReportRepository extends JpaRepository<AbuseReport, UUID> {

    /**
     * The reports in a state for the moderation page, the latest first.
     *
     * @param status   open or handled
     * @param pageable which page and how many on it
     * @return the reports on that page, with their documents
     */
    @EntityGraph(attributePaths = "document")
    Page<AbuseReport> findByStatusOrderByCreatedAtDesc(ReportStatus status, Pageable pageable);

    /**
     * How many reports are in a state, e.g. the open ones for the badge in the admin menu.
     *
     * @param status the state
     * @return the count
     */
    long countByStatus(ReportStatus status);

    /**
     * Whether a link was handled in a certain way, e.g. removed because of a report, which changes what its error
     * page says.
     *
     * @param documentId the reported document
     * @param resolution how a report was handled, as stored
     * @return true when at least one of its reports was handled that way
     */
    boolean existsByDocumentIdAndResolution(UUID documentId, String resolution);

    /**
     * Whether the same visitor already reported this link recently, so repeated reports are not stored twice.
     *
     * @param documentId   the reported document
     * @param reporterHash the visitor's address, hashed with the site's secret so it cannot be read back
     * @param after        the start of the period to look at
     * @return true when there is such a report
     */
    boolean existsByDocumentIdAndReporterHashAndCreatedAtAfter(UUID documentId, String reporterHash, Instant after);
}
