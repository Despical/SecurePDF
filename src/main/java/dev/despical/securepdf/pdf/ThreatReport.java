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

package dev.despical.securepdf.pdf;

import java.util.List;

/**
 * Result of analyzing one PDF, persisted as JSON on the blob.
 *
 * @param level         overall verdict
 * @param score         0-100 risk score
 * @param removedCount  number of constructs stripped by the sanitizer
 * @param findings      individual findings, most severe first
 * @param scanEngine    antivirus engine that cleared the file, if any
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
public record ThreatReport(RiskLevel level, int score, int removedCount, List<Finding> findings, String scanEngine) {

    /**
     * @param code     what was found
     * @param severity copied from the code at analysis time
     * @param count    how many occurrences
     * @param removed  whether the sanitizer stripped it
     * @param samples  a few examples (link domains, file names), may be empty
     */
    public record Finding(ThreatCode code, Severity severity, int count, boolean removed, List<String> samples) {

        public String key() {
            return code.key();
        }
    }
}
