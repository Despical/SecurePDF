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

package dev.despical.securepdf.document.api.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/**
 * New share settings for a document, set by its uploader. Retention counts
 * from the upload time. A null password keeps the current one, a blank one
 * removes it.
 *
 * @author Despical
 * <p>
 * Created at 03.12.2026
 */
public record SharingUpdateRequest(
    @Min(1) @Max(365) Integer retentionDays,
    @Size(max = 128) String password,
    Boolean oneTime,
    Boolean editable
) {
}
