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

package dev.despical.securepdf.ratelimit;

import java.util.Locale;

import dev.despical.securepdf.common.error.APIException;
import dev.despical.securepdf.common.error.ErrorCode;
import dev.despical.securepdf.config.AppProperties;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.BucketConfiguration;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.distributed.ExpirationAfterWriteStrategy;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import io.github.bucket4j.redis.lettuce.Bucket4jLettuce;
import io.lettuce.core.RedisClient;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * Distributed token buckets backed by Redis, shared by every app instance.
 * When Redis is unreachable requests are let through: rate limiting protects
 * capacity, it is not worth an outage.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Slf4j
@Service
public class RateLimitService {

    /**
     * Named limits. Capacity and refill period come from {@link AppProperties.RateLimit}.
     */
    public enum Limit {
        UPLOAD,
        API,
        LOGIN,
        UNLOCK
    }

    private final AppProperties.RateLimit properties;
    private final LettuceConnectionFactory connectionFactory;
    private final MeterRegistry meterRegistry;

    private volatile ProxyManager<byte[]> proxyManager;

    public RateLimitService(
        AppProperties properties,
        LettuceConnectionFactory connectionFactory,
        MeterRegistry meterRegistry
    ) {
        this.properties = properties.rateLimit();
        this.connectionFactory = connectionFactory;
        this.meterRegistry = meterRegistry;
    }

    /**
     * Consumes one token for {@code subject} or throws a 429.
     */
    public void consume(Limit limit, String subject, HttpServletResponse response) {
        if (!properties.enabled()) {
            return;
        }

        ConsumptionProbe probe;

        try {
            byte[] key = ("rl:" + limit.name().toLowerCase(Locale.ROOT) + ':' + subject).getBytes(StandardCharsets.UTF_8);
            probe = proxyManager().builder().build(key, () -> configuration(limit)).tryConsumeAndReturnRemaining(1);
        } catch (RuntimeException exception) {
            log.warn("Rate limiter unavailable, allowing request: {}", exception.getMessage());
            return;
        }

        if (response != null) {
            response.setHeader("RateLimit-Remaining", String.valueOf(probe.getRemainingTokens()));
        }

        if (!probe.isConsumed()) {
            long seconds = Math.max(1, TimeUnit.NANOSECONDS.toSeconds(probe.getNanosToWaitForRefill()));

            if (response != null) {
                response.setHeader("Retry-After", String.valueOf(seconds));
            }

            meterRegistry.counter("securepdf.ratelimit.rejected", "limit", limit.name()).increment();
            throw new APIException(HttpStatus.TOO_MANY_REQUESTS, ErrorCode.RATE_LIMITED, seconds);
        }
    }

    private BucketConfiguration configuration(Limit limit) {
        Bandwidth bandwidth = switch (limit) {
            case UPLOAD -> greedy(properties.uploadsPerHour(), Duration.ofHours(1));
            case API -> greedy(properties.apiPerMinute(), Duration.ofMinutes(1));
            case LOGIN -> greedy(properties.loginsPerFifteenMinutes(), Duration.ofMinutes(15));
            case UNLOCK -> greedy(properties.unlockPerFifteenMinutes(), Duration.ofMinutes(15));
        };

        return BucketConfiguration.builder().addLimit(bandwidth).build();
    }

    private static Bandwidth greedy(int capacity, Duration period) {
        return Bandwidth.builder().capacity(capacity).refillGreedy(capacity, period).build();
    }

    private ProxyManager<byte[]> proxyManager() {
        ProxyManager<byte[]> local = proxyManager;

        if (local == null) {
            synchronized (this) {
                local = proxyManager;

                if (local == null) {
                    RedisClient client = (RedisClient) connectionFactory.getNativeClient();
                    local = Bucket4jLettuce.casBasedBuilder(client)
                        .expirationAfterWrite(ExpirationAfterWriteStrategy
                            .basedOnTimeForRefillingBucketUpToMax(Duration.ofMinutes(1)))
                        .build();
                    proxyManager = local;
                }
            }
        }

        return local;
    }
}
