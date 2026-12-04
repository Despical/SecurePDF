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

package dev.despical.securepdf.common.error;

import java.util.Locale;

/**
 * Stable error identifiers exposed in Problem Details responses as
 * {@code code}. Clients may switch on them, so existing values must never be
 * renamed.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
public enum ErrorCode {

    NOT_FOUND,
    GONE,
    FORBIDDEN,
    VALIDATION,
    EMPTY_FILE,
    FILE_TOO_LARGE,
    NOT_A_PDF,
    PASSWORD_PROTECTED,
    TOO_MANY_PAGES,
    CORRUPTED_PDF,
    MALWARE_DETECTED,
    BLOCKED_CONTENT,
    SCAN_UNAVAILABLE,
    PROCESSING_TIMEOUT,
    SERVER_BUSY,
    UPLOADS_DISABLED,
    INVALID_RETENTION,
    RATE_LIMITED,
    IDEMPOTENCY_IN_PROGRESS,
    INVALID_TOKEN,
    INTERNAL,
    DOCUMENT_BLOCKED,
    REMOVED_FOR_VIOLATION;

    public String key() {
        return "error." + name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
}
