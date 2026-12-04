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

package dev.despical.securepdf.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;

import java.nio.file.Path;
import java.time.Duration;

/**
 * Strongly typed view of every {@code securepdf.*} property. Values that admins
 * may tune at runtime live in {@code app_setting} instead, these are the hard
 * limits and wiring that require a restart to change.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Validated
@ConfigurationProperties(prefix = "securepdf")
public record AppProperties(
    @NotBlank @DefaultValue("http://localhost:8080") String baseUrl,
    @Valid @NotNull @DefaultValue Storage storage,
    @Valid @NotNull @DefaultValue Upload upload,
    @Valid @NotNull @DefaultValue ClamAv clamav,
    @Valid @NotNull @DefaultValue Security security,
    @Valid @NotNull @DefaultValue RateLimit rateLimit,
    @Valid @NotNull @DefaultValue Idempotency idempotency
) {

    public String baseUrlNoSlash() {
        return baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    /**
     * Where sanitized files are kept and how they are handed to clients.
     *
     * @param path           root directory for stored PDFs
     * @param accelRedirect  when true the app answers with {@code X-Accel-Redirect}
     *                       and lets nginx stream the bytes
     * @param accelPrefix    internal nginx location that maps to {@code path}
     */
    public record Storage(
        @NotNull @DefaultValue("./data/files") Path path,
        @DefaultValue("false") boolean accelRedirect,
        @NotBlank @DefaultValue("/_protected/") String accelPrefix
    ) {
    }

    /**
     * Hard ceilings for the upload pipeline. The runtime limit configured in the
     * admin panel can never exceed {@code hardMaxSize}.
     */
    public record Upload(
        @NotNull @DefaultValue("100MB") DataSize hardMaxSize,
        @Min(1) @DefaultValue("10000") int hardMaxPages,
        @NotNull @DefaultValue("90s") Duration processingTimeout,
        @Min(1) @DefaultValue("4") int maxConcurrent,
        @NotNull @DefaultValue("20s") Duration queueTimeout
    ) {
    }

    /**
     * Connection to a {@code clamd} daemon used for antivirus scanning.
     */
    public record ClamAv(
        @DefaultValue("false") boolean enabled,
        @NotBlank @DefaultValue("localhost") String host,
        @DefaultValue("3310") int port,
        @NotNull @DefaultValue("60s") Duration timeout,
        @DefaultValue("false") boolean failOpen
    ) {
    }

    /**
     * Secrets and lifetimes for admin authentication and document links.
     */
    public record Security(
        @NotBlank String jwtSecret,
        @NotBlank String linkSecret,
        @NotNull @DefaultValue("15m") Duration accessTokenTtl,
        @NotNull @DefaultValue("30d") Duration refreshTokenTtl,
        @NotNull @DefaultValue("2h") Duration fileTokenTtl,
        @DefaultValue("true") boolean secureCookies,
        @Min(1) @DefaultValue("5") int maxFailedLogins,
        @NotNull @DefaultValue("15m") Duration lockDuration,
        @DefaultValue("") String bootstrapUsername,
        @DefaultValue("") String bootstrapPassword
    ) {
    }

    /**
     * Token bucket sizes, enforced per client IP through Redis.
     */
    public record RateLimit(
        @DefaultValue("true") boolean enabled,
        @Min(1) @DefaultValue("30") int uploadsPerHour,
        @Min(1) @DefaultValue("300") int apiPerMinute,
        @Min(1) @DefaultValue("10") int loginsPerFifteenMinutes,
        @Min(1) @DefaultValue("10") int unlockPerFifteenMinutes
    ) {
    }

    /**
     * How long an {@code Idempotency-Key} and its stored response are remembered.
     */
    public record Idempotency(
        @NotNull @DefaultValue("24h") Duration ttl,
        @NotNull @DefaultValue("2m") Duration lockTtl
    ) {
    }
}
