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

package dev.despical.securepdf.common;

import jakarta.servlet.http.HttpServletRequest;
import lombok.experimental.UtilityClass;

/**
 * Resolves the caller's address. Forwarded headers from nginx are already
 * applied by Tomcat's remote IP valve, so {@link HttpServletRequest#getRemoteAddr()}
 * is trustworthy here. Stored values are always hashed, never the raw IP.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@UtilityClass
public class ClientIp {

    public String of(HttpServletRequest request) {
        String address = request.getRemoteAddr();
        return address == null ? "unknown" : address;
    }

    /**
     * One way hash used when an address has to be persisted, e.g. for abuse
     * reports. Keeps the data useful for correlation without storing PII.
     */
    public String hashed(HttpServletRequest request, String pepper) {
        return Hashing.sha256Hex(pepper + '|' + of(request)).substring(0, 32);
    }
}
