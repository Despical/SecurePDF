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

import dev.despical.securepdf.admin.monitoring.MonitoringService;
import dev.despical.securepdf.config.AppProperties;
import dev.despical.securepdf.pdf.PwnedPdf;
import dev.despical.securepdf.settings.SettingsService;
import dev.despical.securepdf.stats.StatsService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;

/**
 * Static and marketing pages plus crawler files.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Controller
@RequiredArgsConstructor
public class PageController {

    private final SettingsService settings;
    private final StatsService stats;
    private final AppProperties properties;
    private final PwnedPdf pwnedPdf;
    private final MonitoringService monitoring;

    @GetMapping("/")
    public String home(Model model) {
        model.addAttribute("settings", settings.current());
        model.addAttribute("retentionChoices", settings.retentionChoices());
        model.addAttribute("stats", stats.publicStats());
        return "pages/home";
    }

    @GetMapping("/security")
    public String security() {
        return "pages/security";
    }

    @GetMapping("/privacy")
    public String privacy(Model model) {
        model.addAttribute("settings", settings.current());
        return "pages/privacy";
    }

    @GetMapping("/terms")
    public String terms() {
        return "pages/terms";
    }

    @GetMapping("/status")
    public String status(Model model) {
        model.addAttribute("status", monitoring.publicStatus());
        model.addAttribute("uploadsEnabled", settings.current().uploadsEnabled());
        return "pages/status";
    }

    @GetMapping("/pwned")
    public String pwned() {
        return "pages/pwned";
    }

    /** The harmless "fake virus" offered on the pwned page. */
    @GetMapping(path = "/pwned/download", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> pwnedDownload() {
        Locale locale = LocaleContextHolder.getLocale();
        ContentDisposition disposition = ContentDisposition.attachment()
            .filename(pwnedPdf.filename(locale), StandardCharsets.UTF_8)
            .build();

        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
            .header(HttpHeaders.VARY, HttpHeaders.ACCEPT_LANGUAGE + ", " + HttpHeaders.COOKIE)
            .header("X-Content-Type-Options", "nosniff")
            .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate())
            .body(pwnedPdf.bytes(locale));
    }

    @GetMapping(path = "/robots.txt", produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> robots() {
        String body = """
            User-agent: *
            Allow: /$
            Allow: /security
            Allow: /privacy
            Allow: /terms
            Allow: /pwned
            Disallow: /d/
            Disallow: /files/
            Disallow: /admin
            Disallow: /api/

            Sitemap: %s/sitemap.xml
            """.formatted(properties.baseUrlNoSlash());
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofDays(1))).body(body);
    }

    @GetMapping(path = "/sitemap.xml", produces = MediaType.APPLICATION_XML_VALUE)
    public ResponseEntity<String> sitemap() {
        String base = properties.baseUrlNoSlash();
        StringBuilder body = new StringBuilder("""
            <?xml version="1.0" encoding="UTF-8"?>
            <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
            """);

        for (String path : new String[]{"/", "/security", "/pwned", "/privacy", "/terms"}) {
            body.append("  <url><loc>").append(base).append(path).append("</loc></url>\n");
        }

        body.append("</urlset>\n");
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofDays(1))).body(body.toString());
    }

    @GetMapping(path = "/.well-known/security.txt", produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> securityTxt() {
        String body = """
            Contact: https://github.com/Despical/SecurePDF/security/advisories/new
            Preferred-Languages: en, tr
            Canonical: %s/.well-known/security.txt
            Expires: 2027-12-31T23:59:59.000Z
            """.formatted(properties.baseUrlNoSlash());
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofDays(1))).body(body);
    }
}
