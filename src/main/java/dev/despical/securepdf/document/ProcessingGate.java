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

import dev.despical.securepdf.common.error.ApiException;
import dev.despical.securepdf.common.error.ErrorCode;
import dev.despical.securepdf.config.AppProperties;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Bounds how many PDFs are processed at once and how long each may take.
 * Parsing hostile files is CPU and memory heavy, so instead of letting a burst
 * of uploads starve the JVM, extra requests wait briefly and then get a 503.
 *
 * <p>The permit is released by the worker itself, so a task that ignores the
 * interrupt after a timeout still counts against the limit until it ends.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Component
public class ProcessingGate implements AutoCloseable {

    private final Semaphore permits;
    private final Duration queueTimeout;
    private final Duration processingTimeout;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final AtomicInteger active = new AtomicInteger();
    private final AtomicInteger waiting = new AtomicInteger();

    public ProcessingGate(AppProperties properties, MeterRegistry registry) {
        AppProperties.Upload upload = properties.upload();
        this.permits = new Semaphore(upload.maxConcurrent(), true);
        this.queueTimeout = upload.queueTimeout();
        this.processingTimeout = upload.processingTimeout();

        Gauge.builder("securepdf.processing.active", active, AtomicInteger::get).register(registry);
        Gauge.builder("securepdf.processing.waiting", waiting, AtomicInteger::get).register(registry);
    }

    public <T> T run(Callable<T> task) {
        waiting.incrementAndGet();

        try {
            if (!permits.tryAcquire(queueTimeout.toMillis(), TimeUnit.MILLISECONDS)) {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, ErrorCode.SERVER_BUSY);
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, ErrorCode.SERVER_BUSY);
        } finally {
            waiting.decrementAndGet();
        }

        Future<T> future = executor.submit(() -> {
            active.incrementAndGet();

            try {
                return task.call();
            } finally {
                active.decrementAndGet();
                permits.release();
            }
        });

        try {
            return future.get(processingTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException exception) {
            future.cancel(true);
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, ErrorCode.PROCESSING_TIMEOUT);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            future.cancel(true);
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, ErrorCode.SERVER_BUSY);
        } catch (ExecutionException exception) {
            if (exception.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }

            throw new IllegalStateException("PDF processing failed", exception.getCause());
        }
    }

    public int active() {
        return active.get();
    }

    public int waiting() {
        return waiting.get();
    }

    public int capacity() {
        return permits.availablePermits() + active.get();
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }
}
