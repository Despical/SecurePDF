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

package dev.despical.securepdf.admin.monitoring;

import dev.despical.securepdf.blob.PdfBlobRepository;
import dev.despical.securepdf.document.DocumentRepository;
import dev.despical.securepdf.document.DocumentStatus;
import dev.despical.securepdf.document.ProcessingGate;
import dev.despical.securepdf.pdf.RiskLevel;
import dev.despical.securepdf.report.AbuseReportRepository;
import dev.despical.securepdf.report.ReportStatus;
import dev.despical.securepdf.scan.VirusScanner;
import dev.despical.securepdf.storage.StorageService;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryUsage;
import java.lang.management.OperatingSystemMXBean;
import java.lang.management.RuntimeMXBean;
import java.lang.management.ThreadMXBean;
import java.sql.Date;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Collects everything the admin dashboard shows: content statistics, the
 * upload history, JVM and host figures and the health of dependencies.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Service
@RequiredArgsConstructor
public class MonitoringService {

    private static final int HISTORY_DAYS = 14;
    /** The public status page checks the services at most this often, however often it is opened. */
    private static final Duration STATUS_TTL = Duration.ofSeconds(30);

    private final DocumentRepository documents;
    private final PdfBlobRepository blobs;
    private final AbuseReportRepository reports;
    private final StorageService storage;
    private final ProcessingGate gate;
    private final VirusScanner scanner;
    private final JdbcTemplate jdbc;
    private final RedisConnectionFactory redis;
    private final MeterRegistry meterRegistry;

    private volatile PublicStatus publicStatus;

    public Dashboard dashboard() {
        Instant now = Instant.now();
        Instant dayAgo = now.minus(Duration.ofDays(1));

        Map<RiskLevel, Long> risk = new EnumMap<>(RiskLevel.class);

        for (RiskLevel level : RiskLevel.values()) {
            risk.put(level, 0L);
        }

        for (Object[] row : blobs.countByRiskLevel()) {
            risk.put((RiskLevel) row[0], ((Number) row[1]).longValue());
        }

        return new Dashboard(
            documents.count(),
            documents.countByStatus(DocumentStatus.ACTIVE),
            documents.countByCreatedAtAfter(dayAgo),
            documents.sumViews(),
            blobs.sumRemovedThreats(),
            blobs.sumStoredBytes(),
            reports.countByStatus(ReportStatus.OPEN),
            Math.round(blobs.averageProcessingMillis(now.minus(Duration.ofDays(7)))),
            risk,
            history(now),
            system(),
            health()
        );
    }

    private List<DayCount> history(Instant now) {
        LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);
        LocalDate first = today.minusDays(HISTORY_DAYS - 1L);
        Map<LocalDate, Long> counts = new LinkedHashMap<>();

        for (LocalDate day = first; !day.isAfter(today); day = day.plusDays(1)) {
            counts.put(day, 0L);
        }

        for (Object[] row : documents.countPerDay(first.atStartOfDay(ZoneOffset.UTC).toInstant())) {
            LocalDate day = row[0] instanceof Date date ? date.toLocalDate() : LocalDate.parse(row[0].toString());
            counts.put(day, ((Number) row[1]).longValue());
        }

        List<DayCount> result = new ArrayList<>();
        counts.forEach((day, count) -> result.add(new DayCount(day, count)));
        return result;
    }

    private SystemInfo system() {
        MemoryUsage heap = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
        OperatingSystemMXBean os = ManagementFactory.getOperatingSystemMXBean();
        RuntimeMXBean runtime = ManagementFactory.getRuntimeMXBean();
        ThreadMXBean threads = ManagementFactory.getThreadMXBean();

        double cpu = -1;

        if (os instanceof com.sun.management.OperatingSystemMXBean sun) {
            cpu = sun.getProcessCpuLoad();
        }

        Timer timer = meterRegistry.find("securepdf.processing").timer();
        double p95 = 0;

        if (timer != null) {
            var snapshot = timer.takeSnapshot();

            for (var percentile : snapshot.percentileValues()) {
                if (percentile.percentile() == 0.95) {
                    p95 = percentile.value(TimeUnit.MILLISECONDS);
                }
            }
        }

        return new SystemInfo(
            Runtime.version().toString(),
            heap.getUsed(),
            heap.getMax(),
            cpu,
            os.getAvailableProcessors(),
            os.getSystemLoadAverage(),
            threads.getThreadCount(),
            Duration.ofMillis(runtime.getUptime()).truncatedTo(ChronoUnit.SECONDS),
            storage.usableSpace(),
            storage.totalSpace(),
            gate.active(),
            gate.waiting(),
            Math.round(p95)
        );
    }

    /**
     * Service states and uptime for the public status page: up, down, or {@code null} when a service is not used.
     */
    public PublicStatus publicStatus() {
        PublicStatus status = publicStatus;
        Instant now = Instant.now();

        if (status == null || status.checkedAt().plus(STATUS_TTL).isBefore(now)) {
            status = new PublicStatus(health(), Duration.ofMillis(ManagementFactory.getRuntimeMXBean().getUptime())
                .truncatedTo(ChronoUnit.MINUTES), now);
            publicStatus = status;
        }

        return status;
    }

    private Map<String, Boolean> health() {
        Map<String, Boolean> health = new LinkedHashMap<>();
        health.put("PostgreSQL", check(() -> jdbc.queryForObject("select 1", Integer.class) == 1));
        health.put("Redis", check(() -> {
            try (var connection = redis.getConnection()) {
                return "PONG".equalsIgnoreCase(connection.ping());
            }
        }));
        health.put("ClamAV", scanner.engine() == null ? null : check(scanner::ping));
        return health;
    }

    private static Boolean check(java.util.function.BooleanSupplier supplier) {
        try {
            return supplier.getAsBoolean();
        } catch (RuntimeException exception) {
            return false;
        }
    }

    public record Dashboard(long totalDocuments, long activeDocuments, long uploadsLastDay, long totalViews,
                            long threatsRemoved, long storedBytes, long openReports, long avgProcessingMillis,
                            Map<RiskLevel, Long> riskBreakdown, List<DayCount> history, SystemInfo system,
                            Map<String, Boolean> health) {

        public long maxPerDay() {
            return Math.max(1, history.stream().mapToLong(DayCount::count).max().orElse(1));
        }

        public long riskTotal() {
            return Math.max(1, riskBreakdown.values().stream().mapToLong(Long::longValue).sum());
        }
    }

    public record PublicStatus(Map<String, Boolean> services, Duration uptime, Instant checkedAt) {

        public boolean allUp() {
            return services.values().stream().noneMatch(Boolean.FALSE::equals);
        }
    }

    public record DayCount(LocalDate day, long count) {
    }

    public record SystemInfo(String javaVersion, long heapUsed, long heapMax, double cpuLoad, int processors,
                             double systemLoad, int threads, Duration uptime, long diskFree, long diskTotal,
                             int processingActive, int processingWaiting, long processingP95Millis) {

        public int heapPercent() {
            return heapMax <= 0 ? 0 : (int) (heapUsed * 100 / heapMax);
        }

        public int diskPercent() {
            return diskTotal <= 0 ? 0 : (int) ((diskTotal - diskFree) * 100 / diskTotal);
        }

        public int cpuPercent() {
            return cpuLoad < 0 ? 0 : (int) Math.round(cpuLoad * 100);
        }
    }
}
