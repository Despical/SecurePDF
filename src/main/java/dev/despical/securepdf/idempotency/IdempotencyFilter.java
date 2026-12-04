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

package dev.despical.securepdf.idempotency;

import java.util.Locale;

import dev.despical.securepdf.common.Hashing;
import dev.despical.securepdf.config.AppProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * Implements the {@code Idempotency-Key} header for unsafe API calls.
 *
 * <ol>
 *   <li>A stored response for the key is replayed verbatim with
 *       {@code Idempotent-Replayed: true}.</li>
 *   <li>Otherwise a short lived lock is taken. A concurrent request with the
 *       same key gets {@code 409 Conflict} instead of doing the work twice.</li>
 *   <li>After the request, non 5xx JSON responses are stored for the
 *       configured TTL. Server errors are not stored so the client can retry.</li>
 * </ol>
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Slf4j
@Component
@RequiredArgsConstructor
@Order(Ordered.HIGHEST_PRECEDENCE + 30)
public class IdempotencyFilter extends OncePerRequestFilter {

    public static final String HEADER = "Idempotency-Key";

    private static final Pattern VALID_KEY = Pattern.compile("[A-Za-z0-9_.:-]{8,100}");
    private static final int MAX_STORED_BODY = 256 * 1024;

    private final StringRedisTemplate redis;
    private final JsonMapper jsonMapper;
    private final AppProperties properties;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String method = request.getMethod();
        return !request.getRequestURI().startsWith("/api/")
            || !("POST".equals(method) || "PUT".equals(method) || "PATCH".equals(method) || "DELETE".equals(method))
            || request.getHeader(HEADER) == null;
    }

    @Override
    protected void doFilterInternal(
        HttpServletRequest request,
        @NonNull HttpServletResponse response,
        @NonNull FilterChain chain
    )
        throws ServletException, IOException {
        String key = request.getHeader(HEADER);

        if (!VALID_KEY.matcher(key).matches()) {
            problem(response, 400, "VALIDATION", "Idempotency-Key must be 8-100 characters of [A-Za-z0-9_.:-].");
            return;
        }

        String scope = Hashing.sha256Hex(request.getMethod() + ' ' + request.getRequestURI() + ' ' + key);
        String responseKey = "idem:res:" + scope;
        String lockKey = "idem:lock:" + scope;

        String stored;

        try {
            stored = redis.opsForValue().get(responseKey);
        } catch (RuntimeException exception) {
            log.warn("Idempotency store unavailable, processing without it: {}", exception.getMessage());
            chain.doFilter(request, response);
            return;
        }

        if (stored != null) {
            replay(jsonMapper.readValue(stored, StoredResponse.class), response);
            return;
        }

        Boolean locked = redis.opsForValue().setIfAbsent(lockKey, "1", properties.idempotency().lockTtl());

        if (!Boolean.TRUE.equals(locked)) {
            problem(response, 409, "IDEMPOTENCY_IN_PROGRESS",
                "A request with this Idempotency-Key is still being processed.");
            return;
        }

        ContentCachingResponseWrapper wrapper = new ContentCachingResponseWrapper(response);

        try {
            chain.doFilter(request, wrapper);
            store(responseKey, wrapper);
        } finally {
            redis.delete(lockKey);
            wrapper.copyBodyToResponse();
        }
    }

    private void store(String responseKey, ContentCachingResponseWrapper wrapper) {
        int status = wrapper.getStatus();
        String contentType = wrapper.getContentType();
        byte[] body = wrapper.getContentAsByteArray();

        if (status >= 500 || body.length > MAX_STORED_BODY) {
            return;
        }

        if (body.length > 0 && (contentType == null || !contentType.contains("json"))) {
            return;
        }

        StoredResponse record = new StoredResponse(status, contentType, wrapper.getHeader(HttpHeaders.LOCATION),
            new String(body, StandardCharsets.UTF_8));
        redis.opsForValue().set(responseKey, jsonMapper.writeValueAsString(record), properties.idempotency().ttl());
    }

    private static void replay(StoredResponse stored, HttpServletResponse response) throws IOException {
        response.setStatus(stored.status());
        response.setHeader("Idempotent-Replayed", "true");

        if (stored.location() != null) {
            response.setHeader(HttpHeaders.LOCATION, stored.location());
        }

        if (stored.contentType() != null) {
            response.setContentType(stored.contentType());
        }

        response.getOutputStream().write(stored.body().getBytes(StandardCharsets.UTF_8));
    }

    private static void problem(HttpServletResponse response, int status, String code, String detail)
        throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("""
            {"type":"https://securepdf.despical.dev/problems/%s","status":%d,"code":"%s","detail":"%s"}"""
            .formatted(code.toLowerCase(Locale.ROOT).replace('_', '-'), status, code, detail));
    }

    record StoredResponse(int status, String contentType, String location, String body) {
    }
}
