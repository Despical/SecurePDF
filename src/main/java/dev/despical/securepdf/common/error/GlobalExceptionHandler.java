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

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import dev.despical.securepdf.web.GlobalModelAdvice;

import java.net.URI;
import java.util.HashMap;
import java.util.Map;

/**
 * Turns exceptions into RFC 9457 Problem Details for {@code /api/**} calls and
 * into friendly error pages for everything else.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Slf4j
@ControllerAdvice
@RequiredArgsConstructor
public class GlobalExceptionHandler {

    private static final String PROBLEM_BASE = "https://pdf.despical.dev/problems/";

    private final MessageSource messageSource;
    private final GlobalModelAdvice modelAdvice;

    @ExceptionHandler(APIException.class)
    public Object handleApi(APIException exception, HttpServletRequest request, HttpServletResponse response) {
        return respond(request, response, exception.getStatus(), exception.getCode(), exception.getArguments());
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public Object handleTooLarge(HttpServletRequest request, HttpServletResponse response) {
        return respond(request, response, HttpStatus.CONTENT_TOO_LARGE, ErrorCode.FILE_TOO_LARGE);
    }

    @ExceptionHandler(MultipartException.class)
    public Object handleMultipart(HttpServletRequest request, HttpServletResponse response) {
        return respond(request, response, HttpStatus.BAD_REQUEST, ErrorCode.EMPTY_FILE);
    }

    // An id in the path that is not even an id (/d/abc) names nothing: it is a missing page, not a bad request.
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public Object handleTypeMismatch(
        MethodArgumentTypeMismatchException exception,
        HttpServletRequest request,
        HttpServletResponse response
    ) {
        if (exception.getParameter().hasParameterAnnotation(PathVariable.class)) {
            return respond(request, response, HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND);
        }

        return respond(request, response, HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION);
    }

    // A body that is not JSON, or JSON of the wrong shape, is the caller's mistake, not ours.
    @ExceptionHandler({BindException.class, MissingServletRequestParameterException.class,
        MissingRequestHeaderException.class,
        HttpMessageNotReadableException.class, HandlerMethodValidationException.class})
    public Object handleValidation(HttpServletRequest request, HttpServletResponse response) {
        return respond(request, response, HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION);
    }

    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    public Object handleNoResource(HttpServletRequest request, HttpServletResponse response) {
        return respond(request, response, HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public Object handleMethodNotAllowed(
        HttpRequestMethodNotSupportedException exception,
        HttpServletRequest request,
        HttpServletResponse response
    ) {
        if (exception.getSupportedHttpMethods() != null) {
            response.setHeader("Allow", String.join(", ", exception.getSupportedHttpMethods().stream()
                .map(HttpMethod::name).toList()));
        }

        return respond(request, response, HttpStatus.METHOD_NOT_ALLOWED, ErrorCode.VALIDATION);
    }

    @ExceptionHandler(Exception.class)
    public Object handleUnexpected(Exception exception, HttpServletRequest request, HttpServletResponse response) {
        log.error("Unhandled exception on {} {}", request.getMethod(), request.getRequestURI(), exception);
        return respond(request, response, HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL);
    }

    private Object respond(
        HttpServletRequest request,
        HttpServletResponse response,
        HttpStatus status,
        ErrorCode code,
        Object... arguments
    ) {
        String message = messageSource.getMessage(code.key(), arguments, code.key(), LocaleContextHolder.getLocale());

        if (request.getRequestURI().startsWith("/api/")) {
            ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, message);
            problem.setType(URI.create(PROBLEM_BASE + code.name().toLowerCase(Locale.ROOT).replace('_', '-')));
            problem.setTitle(status.getReasonPhrase());
            problem.setInstance(URI.create(request.getRequestURI()));
            problem.setProperty("code", code.name());
            return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
        }

        response.setStatus(status.value());
        // @ModelAttribute methods do not run for exception handler views.
        Map<String, Object> model = new HashMap<>(modelAdvice.common(request));
        model.put("status", status.value());
        model.put("code", code.name());
        model.put("message", message);
        ModelAndView view = new ModelAndView("error/error", model);
        view.setStatus(status);
        return view;
    }
}
