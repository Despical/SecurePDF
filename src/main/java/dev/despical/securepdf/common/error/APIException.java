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

import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * Exception that carries an HTTP status and a stable machine readable error
 * code. The code doubles as the i18n key suffix ({@code error.<code>}).
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Getter
public class APIException extends RuntimeException {

    private final HttpStatus status;
    private final ErrorCode code;
    private final transient Object[] arguments;

    public APIException(HttpStatus status, ErrorCode code, Object... arguments) {
        super(code.key());
        this.status = status;
        this.code = code;
        this.arguments = arguments;
    }

    public static APIException notFound() {
        return new APIException(HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND);
    }

    public static APIException gone() {
        return new APIException(HttpStatus.GONE, ErrorCode.GONE);
    }

    public static APIException forbidden() {
        return new APIException(HttpStatus.FORBIDDEN, ErrorCode.FORBIDDEN);
    }

    public static APIException badRequest(ErrorCode code, Object... arguments) {
        return new APIException(HttpStatus.BAD_REQUEST, code, arguments);
    }
}
