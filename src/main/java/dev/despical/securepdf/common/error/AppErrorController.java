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

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * Replaces the white label page for errors that never reach a controller,
 * such as exceptions thrown by servlet filters.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Controller
@RequiredArgsConstructor
public class AppErrorController implements ErrorController {

    private final MessageSource messageSource;

    @RequestMapping("/error")
    public Object error(HttpServletRequest request, Model model) {
        Object attribute = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        HttpStatus status = attribute instanceof Integer code ? HttpStatus.resolve(code) : null;

        if (status == null) {
            status = HttpStatus.INTERNAL_SERVER_ERROR;
        }

        ErrorCode code = switch (status) {
            case NOT_FOUND, METHOD_NOT_ALLOWED -> ErrorCode.NOT_FOUND;
            case FORBIDDEN, UNAUTHORIZED -> ErrorCode.FORBIDDEN;
            case CONTENT_TOO_LARGE -> ErrorCode.FILE_TOO_LARGE;
            case TOO_MANY_REQUESTS -> ErrorCode.RATE_LIMITED;
            case BAD_REQUEST -> ErrorCode.VALIDATION;
            default -> ErrorCode.INTERNAL;
        };

        String message = messageSource.getMessage(code.key(), null, code.key(), LocaleContextHolder.getLocale());
        Object uri = request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI);

        if (uri instanceof String path && path.startsWith("/api/")) {
            ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, message);
            problem.setProperty("code", code.name());
            return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
        }

        model.addAttribute("status", status.value());
        model.addAttribute("code", code.name());
        model.addAttribute("message", message);
        return "error/error";
    }
}
