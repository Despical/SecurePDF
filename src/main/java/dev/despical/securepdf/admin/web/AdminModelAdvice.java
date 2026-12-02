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

package dev.despical.securepdf.admin.web;

import dev.despical.securepdf.admin.AdminException;
import dev.despical.securepdf.admin.auth.AdminPrincipal;
import dev.despical.securepdf.report.AbuseReportRepository;
import dev.despical.securepdf.report.ReportStatus;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Shared model for every admin page (current admin, navigation badge) and the
 * translation of {@link AdminException}s into a redirect with a message.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@RequiredArgsConstructor
@Order(Ordered.HIGHEST_PRECEDENCE)
@ControllerAdvice(basePackageClasses = AdminModelAdvice.class)
public class AdminModelAdvice {

    private final AbuseReportRepository reports;

    @ModelAttribute("me")
    public AdminPrincipal me(@AuthenticationPrincipal AdminPrincipal principal) {
        return principal;
    }

    @ModelAttribute("openReports")
    public long openReports(@AuthenticationPrincipal AdminPrincipal principal) {
        return principal == null ? 0 : reports.countByStatus(ReportStatus.OPEN);
    }

    @ModelAttribute("currentPath")
    public String currentPath(HttpServletRequest request) {
        return request.getRequestURI();
    }

    @ExceptionHandler(AdminException.class)
    public String handle(AdminException exception, HttpServletRequest request) {
        // Go back to the page the form was submitted from, but never leave the admin area.
        String target = "/admin";
        String referer = request.getHeader("Referer");

        if (referer != null) {
            try {
                String path = java.net.URI.create(referer).getPath();

                if (path != null && path.startsWith("/admin")) {
                    target = path;
                }
            } catch (IllegalArgumentException ignored) {
                // keep the default
            }
        }

        return "redirect:" + UriComponentsBuilder.fromPath(target)
            .queryParam("error", exception.getMessageKey()).build().toUriString();
    }
}
