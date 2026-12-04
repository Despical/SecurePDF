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

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * When a link was opened and on what kind of device, for its uploader. Nothing that
 * identifies the visitor is kept.
 *
 * @author Despical
 * <p>
 * Created at 04.12.2026
 */
@Component
@RequiredArgsConstructor
public class ViewLog {

    private final JdbcTemplate jdbc;

    public void record(UUID documentId, Instant at, Device device) {
        jdbc.update("insert into document_view (document_id, viewed_at, device) values (?, ?, ?)",
            documentId, Timestamp.from(at), device.name());
    }

    /**
     * The newest views first.
     */
    public List<View> recent(UUID documentId, int limit) {
        return jdbc.query("select viewed_at, device from document_view where document_id = ? order by viewed_at desc limit ?",
            (row, index) -> new View(row.getTimestamp(1).toInstant(), Device.valueOf(row.getString(2))),
            documentId, limit);
    }

    /**
     * How many opens came from each kind of device.
     */
    public Map<Device, Long> devices(UUID documentId) {
        Map<Device, Long> counts = new EnumMap<>(Device.class);
        jdbc.query("select device, count(*) from document_view where document_id = ? group by device",
            row -> {
                counts.put(Device.valueOf(row.getString(1)), row.getLong(2));
            }, documentId);
        return counts;
    }

    public record View(Instant at, Device device) {
    }

    public enum Device {
        DESKTOP, MOBILE, TABLET;

        /**
         * A rough guess from the user agent; anything unknown counts as a desktop.
         */
        public static Device of(String userAgent) {
            String agent = userAgent == null ? "" : userAgent.toLowerCase(Locale.ROOT);

            if (agent.contains("ipad") || agent.contains("tablet")) {
                return TABLET;
            }

            return agent.contains("mobi") || agent.contains("android") || agent.contains("iphone") ? MOBILE : DESKTOP;
        }
    }
}
