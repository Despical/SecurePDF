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

package dev.despical.securepdf.settings;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import java.util.ArrayList;
import java.util.List;

/**
 * Snapshot of the admin tunable settings.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
public record RuntimeSettings(
    boolean uploadsEnabled,
    @Min(1) @Max(1024) int maxFileSizeMb,
    @Min(1) @Max(100000) int maxPages,
    @Min(1) @Max(365) int defaultRetentionDays,
    @Min(1) @Max(365) int maxRetentionDays
) {

    public static final String UPLOADS_ENABLED = "uploads-enabled";
    public static final String MAX_FILE_SIZE_MB = "max-file-size-mb";
    public static final String MAX_PAGES = "max-pages";
    public static final String DEFAULT_RETENTION_DAYS = "default-retention-days";
    public static final String MAX_RETENTION_DAYS = "max-retention-days";

    public long maxFileSizeBytes() {
        return maxFileSizeMb * 1024L * 1024L;
    }

    /**
     * Lists the values that differ from {@code other} as {@code key: old → new}, for the audit log.
     */
    public String describeChanges(RuntimeSettings other) {
        List<String> changes = new ArrayList<>();
        diff(changes, UPLOADS_ENABLED, uploadsEnabled, other.uploadsEnabled);
        diff(changes, MAX_FILE_SIZE_MB, maxFileSizeMb, other.maxFileSizeMb);
        diff(changes, MAX_PAGES, maxPages, other.maxPages);
        diff(changes, DEFAULT_RETENTION_DAYS, defaultRetentionDays, other.defaultRetentionDays);
        diff(changes, MAX_RETENTION_DAYS, maxRetentionDays, other.maxRetentionDays);
        return String.join(", ", changes);
    }

    private static void diff(List<String> changes, String key, Object before, Object after) {
        if (!before.equals(after)) {
            changes.add(key + ": " + before + " → " + after);
        }
    }
}
