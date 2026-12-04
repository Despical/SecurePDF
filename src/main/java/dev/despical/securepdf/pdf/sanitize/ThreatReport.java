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

package dev.despical.securepdf.pdf.sanitize;

import java.util.List;
import java.util.Map;
import java.util.Set;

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
     * What the viewer lists as checked, and which finding keys belong to each.
     */
    private static final Map<String, Set<String>> CHECK_GROUPS = Map.of(
        "scripts", Set.of("javascript", "open-action", "additional-actions", "launch-action"),
        "files", Set.of("embedded-executable", "embedded-file", "portfolio"),
        "forms", Set.of("submit-form", "import-data", "xfa-form", "interactive-form"),
        "links", Set.of("remote-goto", "dangerous-uri", "external-links"),
        "media", Set.of("rich-media", "jbig2-images"),
        "structure", Set.of("appended-data", "prepended-data", "incremental-updates", "encryption-removed",
            "signature-invalidated"));

    private static final List<String> CHECK_ORDER = List.of("scripts", "files", "forms", "links", "media", "structure");

    /**
     * The findings summed up per area, in a fixed order, for the viewer's checklist.
     */
    public List<Check> checks() {
        return CHECK_ORDER.stream().map(group -> {
            Set<String> keys = CHECK_GROUPS.get(group);
            int found = 0;
            boolean kept = false;

            for (Finding finding : findings) {
                if (keys.contains(finding.key())) {
                    found += finding.count();
                    kept |= !finding.removed();
                }
            }

            return new Check(group, found, kept);
        }).toList();
    }

    /**
     * @param key   the area, for the label and icon
     * @param found how many things were found there
     * @param kept  whether any of them were left in the rebuilt copy
     */
    public record Check(String key, int found, boolean kept) {
    }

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
