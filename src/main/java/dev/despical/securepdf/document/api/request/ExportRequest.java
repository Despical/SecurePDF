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

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * A downloaded copy with the reader's own changes: highlights drawn in, pages
 * reordered or left out, metadata edited or removed. Every part is optional.
 *
 * @param marks         highlights to draw, on the original page numbers
 * @param pages         pages to keep, 1-based, in their new order; all when absent
 * @param metadata      new metadata values; the file's own when absent
 * @param stripMetadata remove all metadata (wins over {@code metadata})
 *
 * @author Despical
 * <p>
 * Created at 03.12.2026
 */
public record ExportRequest(
    @Valid @Size(max = 2000) List<MarkRequest> marks,
    @Size(max = 5000) List<Integer> pages,
    @Valid MetadataUpdateRequest metadata,
    Boolean stripMetadata
) {

    /**
     * @param page  1-based page number
     * @param style highlight, text, underline or strike
     * @param color {@code #rrggbb}
     * @param rects the areas, as fractions of the page
     * @param onDark for text colour marks, whether the text is light on a dark background
     */
    public record MarkRequest(
        @Min(1) int page,
        @NotNull @Pattern(regexp = "highlight|text|underline|strike") String style,
        @NotNull @Pattern(regexp = "#[0-9a-fA-F]{6}") String color,
        @NotEmpty @Size(max = 200) List<@Valid RectRequest> rects,
        Boolean onDark
    ) {
    }

    public record RectRequest(
        @DecimalMin("0") @DecimalMax("1") double x,
        @DecimalMin("0") @DecimalMax("1") double y,
        @DecimalMin("0") @DecimalMax("1") double w,
        @DecimalMin("0") @DecimalMax("1") double h
    ) {
    }
}
