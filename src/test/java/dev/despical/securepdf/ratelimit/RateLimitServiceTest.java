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

import com.github.fppt.jedismock.RedisServer;
import dev.despical.securepdf.common.error.APIException;
import dev.despical.securepdf.common.error.ErrorCode;
import dev.despical.securepdf.config.AppProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Runs the token buckets against an in-memory Redis, with small limits so
 * that a few requests are enough to reach them.
 *
 * @author Despical
 * <p>
 * Created at 09.12.2026
 */
class RateLimitServiceTest {

    private RedisServer redis;
    private LettuceConnectionFactory connectionFactory;
    private SimpleMeterRegistry meters;

    @BeforeEach
    void startRedis() throws IOException {
        redis = RedisServer.newRedisServer().start();
        connectionFactory = connectionFactory(redis.getBindPort());
        meters = new SimpleMeterRegistry();
    }

    @AfterEach
    void stopRedis() throws IOException {
        connectionFactory.destroy();

        if (redis != null) {
            redis.stop();
        }
    }

    @Test
    void requestsAboveTheLimitAreRefusedWithRetryAfter() {
        RateLimitService service = service(true, 2, 300);
        MockHttpServletResponse response = new MockHttpServletResponse();

        service.consume(RateLimitService.Limit.UPLOAD, "203.0.113.7", response);
        assertThat(response.getHeader("RateLimit-Remaining")).isEqualTo("1");

        service.consume(RateLimitService.Limit.UPLOAD, "203.0.113.7", response);
        assertThat(response.getHeader("RateLimit-Remaining")).isEqualTo("0");

        assertThatThrownBy(() -> service.consume(RateLimitService.Limit.UPLOAD, "203.0.113.7", response))
            .isInstanceOfSatisfying(APIException.class, exception -> {
                assertThat(exception.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
                assertThat(exception.getCode()).isEqualTo(ErrorCode.RATE_LIMITED);
            });

        assertThat(Long.parseLong(response.getHeader("Retry-After"))).isPositive();
        assertThat(meters.counter("securepdf.ratelimit.rejected", "limit", "UPLOAD").count()).isEqualTo(1.0);
    }

    @Test
    void everySubjectAndEveryLimitHasItsOwnBucket() {
        RateLimitService service = service(true, 1, 1);

        service.consume(RateLimitService.Limit.UPLOAD, "198.51.100.1", null);
        service.consume(RateLimitService.Limit.UPLOAD, "198.51.100.2", null);
        service.consume(RateLimitService.Limit.API, "198.51.100.1", null);

        assertThatThrownBy(() -> service.consume(RateLimitService.Limit.UPLOAD, "198.51.100.1", null))
            .isInstanceOf(APIException.class);
        assertThatThrownBy(() -> service.consume(RateLimitService.Limit.API, "198.51.100.1", null))
            .isInstanceOf(APIException.class);
    }

    @Test
    void disabledLimiterNeverRefuses() {
        RateLimitService service = service(false, 1, 1);

        assertThatCode(() -> {
            for (int i = 0; i < 20; i++) {
                service.consume(RateLimitService.Limit.UPLOAD, "192.0.2.9", null);
            }
        }).doesNotThrowAnyException();
    }

    @Test
    void requestsPassWhenRedisIsDown() throws IOException {
        int port = redis.getBindPort();
        redis.stop();
        redis = null;

        LettuceConnectionFactory unreachable = connectionFactory(port);

        try {
            RateLimitService service = new RateLimitService(properties(true, 1, 1), unreachable, meters);

            assertThatCode(() -> {
                service.consume(RateLimitService.Limit.UPLOAD, "192.0.2.10", null);
                service.consume(RateLimitService.Limit.UPLOAD, "192.0.2.10", null);
            }).doesNotThrowAnyException();
        } finally {
            unreachable.destroy();
        }
    }

    @Test
    void filterAnswersWith429AndProblemJson() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(service(true, 30, 2));

        for (int i = 0; i < 2; i++) {
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(request("GET", "/api/v1/documents/x"), new MockHttpServletResponse(), chain);
            assertThat(chain.getRequest()).isNotNull();
        }

        MockHttpServletResponse refused = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request("GET", "/api/v1/documents/x"), refused, chain);

        assertThat(refused.getStatus()).isEqualTo(429);
        assertThat(refused.getContentType()).startsWith("application/problem+json");
        assertThat(refused.getContentAsString()).contains("\"code\":\"RATE_LIMITED\"");
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void filterIgnoresPagesOutsideTheApi() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(service(true, 1, 1));

        for (int i = 0; i < 5; i++) {
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(request("GET", "/privacy"), new MockHttpServletResponse(), chain);
            assertThat(chain.getRequest()).isNotNull();
        }
    }

    private RateLimitService service(boolean enabled, int uploadsPerHour, int apiPerMinute) {
        return new RateLimitService(properties(enabled, uploadsPerHour, apiPerMinute), connectionFactory, meters);
    }

    private static AppProperties properties(boolean enabled, int uploadsPerHour, int apiPerMinute) {
        AppProperties properties = mock(AppProperties.class);
        when(properties.rateLimit()).thenReturn(new AppProperties.RateLimit(enabled, uploadsPerHour, apiPerMinute, 10, 10));
        return properties;
    }

    private static LettuceConnectionFactory connectionFactory(int port) {
        LettuceConnectionFactory factory = new LettuceConnectionFactory(new RedisStandaloneConfiguration("127.0.0.1", port));
        factory.afterPropertiesSet();
        return factory;
    }

    private static MockHttpServletRequest request(String method, String uri) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        request.setRemoteAddr("203.0.113.50");
        return request;
    }
}
