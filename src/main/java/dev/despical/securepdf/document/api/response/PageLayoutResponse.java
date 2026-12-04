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

package dev.despical.securepdf.document.api.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The pages everyone with the link sees after a change by the uploader, and
 * where to load that file from.
 *
 * @param pages       pages of the uploaded file in their order, empty when unchanged
 * @param pageCount   number of pages shown
 * @param fileUrl     the PDF for the viewer
 * @param downloadUrl the PDF as a download
 * @param accessToken file token for the export endpoints
 * @param sha256      SHA-256 of the file now shared
 * @param size        its size in bytes
 * @author Despical
 * <p>
 * Created at 04.12.2026
 */
/**
 * @param fork set when a visitor's change to a view only link went into a copy of their own
 */
public record PageLayoutResponse(
    List<Integer> pages,
    int pageCount,
    String fileUrl,
    String downloadUrl,
    String accessToken,
    String sha256,
    long size,
    Fork fork
) {

    /**
     * The visitor's copy: its link and the delete token that makes them its uploader.
     */
    public record Fork(UUID id, String url, String deleteToken, Instant expiresAt, Instant createdAt) {
    }
}
