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

import dev.despical.securepdf.document.DocumentStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Public, non sensitive state of a share link.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
public record DocumentStatusResponse(UUID id, DocumentStatus status, Instant createdAt, Instant expiresAt,
                                     boolean passwordProtected, boolean oneTime,
                                     boolean editable) {
}
