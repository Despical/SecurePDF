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

package dev.despical.securepdf.document;

/**
 * Lifecycle of a share link. Only {@link #ACTIVE} documents can be opened. A
 * row is never removed from the database so its UUID can never be reissued.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
public enum DocumentStatus {

    /**
     * Viewable.
     */
    ACTIVE,

    /**
     * One time link that has been opened. The file stays reachable for the
     * lifetime of the file token handed out with that single view.
     */
    CONSUMED,

    /**
     * Retention period is over, the file was released from disk.
     */
    EXPIRED,

    /**
     * Removed early by the uploader with the delete token.
     */
    DELETED,

    /**
     * Taken down by an administrator.
     */
    REMOVED;

    public boolean isLive() {
        return this == ACTIVE || this == CONSUMED;
    }
}
