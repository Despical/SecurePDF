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

package dev.despical.securepdf.web;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Small formatting helpers for templates, exposed as {@code @formats}.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Component("formats")
public class Formats {

    private static final String[] UNITS = {"B", "KB", "MB", "GB", "TB"};

    public String bytes(long value) {
        if (value < 1024) {
            return value + " B";
        }

        double size = value;
        int unit = 0;

        while (size >= 1024 && unit < UNITS.length - 1) {
            size /= 1024;
            unit++;
        }

        return String.format(Locale.ROOT, size >= 100 ? "%.0f %s" : "%.1f %s", size, UNITS[unit]);
    }

    /**
     * Locale independent lower case for enum names used in message keys;
     * Thymeleaf's own helper would turn "SUSPICIOUS" into "suspıcıous" in Turkish.
     */
    public String lower(Object value) {
        return value == null ? "" : value.toString().toLowerCase(Locale.ROOT);
    }

    /**
     * Zero based page numbers for a pager: the first and last page, the
     * current one with its neighbours, and -1 where pages are skipped.
     */
    public List<Integer> pages(int current, int total) {
        List<Integer> pages = new ArrayList<>();

        for (int page = 0; page < total; page++) {
            if (page == 0 || page == total - 1 || Math.abs(page - current) <= 1) {
                pages.add(page);
            } else if (pages.getLast() != -1) {
                pages.add(-1);
            }
        }

        return pages;
    }

    public String percent(double value) {
        return String.format(Locale.ROOT, "%.0f%%", value);
    }
}
