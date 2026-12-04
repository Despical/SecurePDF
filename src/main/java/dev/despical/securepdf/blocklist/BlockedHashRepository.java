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

package dev.despical.securepdf.blocklist;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.Set;

/**
 * Stores the fingerprints of files that may not be shared.
 *
 * A fingerprint is the SHA-256 of a file, either the uploaded one or the rebuilt copy, in lower case. An upload
 * whose fingerprint is listed is refused, and blocking a fingerprint also closes every link that shares it.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
public interface BlockedHashRepository extends JpaRepository<BlockedHash, String> {

    /**
     * The blocklist for the admin page, the latest blocks first.
     *
     * @param pageable which page and how many entries on it
     * @return the blocked fingerprints on that page, with who blocked them and why
     */
    Page<BlockedHash> findAllByOrderByCreatedAtDesc(Pageable pageable);

    /**
     * Which of the given fingerprints are on the blocklist, for flagging table rows in one query.
     *
     * @param hashes lower case SHA-256 fingerprints
     * @return the ones that are blocked; empty when none is
     */
    @Query("select b.sha256 from BlockedHash b where b.sha256 in :hashes")
    Set<String> findBlocked(Collection<String> hashes);
}
