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

package dev.despical.securepdf.document.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * A mark kept with a copy, as the viewer stores it.
 *
 * @param page      1-based page number of the copy
 * @param style     highlight, text, underline or strike
 * @param color     {@code #rrggbb}
 * @param rects     the areas, as fractions of the page
 * @param text      the marked text, for the list of marks
 * @param createdAt when it was made, in epoch milliseconds
 * @param hidden    kept but not drawn
 * @param onDark    for text colour marks, whether the text is light on a dark background
 * @author Despical
 * <p>
 * Created at 04.12.2026
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SharedMark(
    @NotBlank @Size(max = 64) String id,
    @Min(1) int page,
    @NotNull @Pattern(regexp = "highlight|text|underline|strike") String style,
    @NotNull @Pattern(regexp = "#[0-9a-fA-F]{6}") String color,
    @NotEmpty @Size(max = 200) @Valid List<ExportRequest.RectRequest> rects,
    @Size(max = 300) String text,
    long createdAt,
    Boolean hidden,
    Boolean onDark
) {
}
