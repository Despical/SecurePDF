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

package dev.despical.securepdf.settings;

import dev.despical.securepdf.config.AppProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads and writes {@link RuntimeSettings}. Values are cached in memory for a
 * short time, which keeps the hot upload path free of extra queries while
 * still propagating changes to every instance within seconds.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Service
@RequiredArgsConstructor
public class SettingsService {

    private static final Duration CACHE_TTL = Duration.ofSeconds(30);

    private final AppSettingRepository repository;
    private final AppProperties properties;

    private volatile Cached cached;

    public RuntimeSettings current() {
        Cached local = cached;

        if (local == null || local.loadedAt().plus(CACHE_TTL).isBefore(Instant.now())) {
            local = new Cached(load(), Instant.now());
            cached = local;
        }

        return local.settings();
    }

    @Transactional
    public RuntimeSettings update(RuntimeSettings settings, String actor) {
        long hardMaxMb = properties.upload().hardMaxSize().toMegabytes();
        int maxFileSize = (int) Math.min(settings.maxFileSizeMb(), hardMaxMb);
        int maxPages = Math.min(settings.maxPages(), properties.upload().hardMaxPages());
        int maxRetention = settings.maxRetentionDays();
        int defaultRetention = Math.min(settings.defaultRetentionDays(), maxRetention);

        Map<String, String> values = Map.of(
            RuntimeSettings.UPLOADS_ENABLED, String.valueOf(settings.uploadsEnabled()),
            RuntimeSettings.MAX_FILE_SIZE_MB, String.valueOf(maxFileSize),
            RuntimeSettings.MAX_PAGES, String.valueOf(maxPages),
            RuntimeSettings.DEFAULT_RETENTION_DAYS, String.valueOf(defaultRetention),
            RuntimeSettings.MAX_RETENTION_DAYS, String.valueOf(maxRetention)
        );

        Instant now = Instant.now();
        values.forEach((key, value) -> {
            AppSetting setting = repository.findById(key).orElseGet(AppSetting::new);
            setting.setKey(key);
            setting.setValue(value);
            setting.setUpdatedBy(actor);
            setting.setUpdatedAt(now);
            repository.save(setting);
        });

        cached = null;
        return current();
    }

    /**
     * Retention choices offered on the upload form.
     */
    public List<Integer> retentionChoices() {
        RuntimeSettings settings = current();
        return List.of(1, 3, 7, 14, 30, 90, 365).stream()
            .filter(days -> days <= settings.maxRetentionDays())
            .toList();
    }

    private RuntimeSettings load() {
        Map<String, String> values = new HashMap<>();
        repository.findAll().forEach(setting -> values.put(setting.getKey(), setting.getValue()));

        long hardMaxMb = properties.upload().hardMaxSize().toMegabytes();
        int maxRetention = intValue(values, RuntimeSettings.MAX_RETENTION_DAYS, 30);

        return new RuntimeSettings(
            Boolean.parseBoolean(values.getOrDefault(RuntimeSettings.UPLOADS_ENABLED, "true")),
            (int) Math.min(intValue(values, RuntimeSettings.MAX_FILE_SIZE_MB, 50), hardMaxMb),
            Math.min(intValue(values, RuntimeSettings.MAX_PAGES, 2000), properties.upload().hardMaxPages()),
            Math.min(intValue(values, RuntimeSettings.DEFAULT_RETENTION_DAYS, 7), maxRetention),
            maxRetention
        );
    }

    private static int intValue(Map<String, String> values, String key, int fallback) {
        try {
            return Integer.parseInt(values.getOrDefault(key, String.valueOf(fallback)));
        } catch (NumberFormatException exception) {
            return fallback;
        }
    }

    private record Cached(RuntimeSettings settings, Instant loadedAt) {
    }
}
