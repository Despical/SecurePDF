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

package dev.despical.securepdf.document.web;

import dev.despical.securepdf.blob.PDFBlob;
import dev.despical.securepdf.common.ClientIP;
import dev.despical.securepdf.common.ShortID;
import dev.despical.securepdf.common.error.APIException;
import dev.despical.securepdf.config.AppProperties;
import dev.despical.securepdf.document.AccessTokenService;
import dev.despical.securepdf.document.Document;
import dev.despical.securepdf.document.DocumentService;
import dev.despical.securepdf.document.ViewLog;
import dev.despical.securepdf.qr.QRCodeService;
import dev.despical.securepdf.ratelimit.RateLimitService;
import dev.despical.securepdf.report.ReportReason;
import dev.despical.securepdf.settings.SettingsService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.Duration;
import java.util.UUID;

/**
 * Server rendered pages around a single document: the viewer, the password
 * prompt and the delete confirmation.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Controller
@RequiredArgsConstructor
public class DocumentPageController {

    private static final String UNLOCK_COOKIE = "spdf_unlock";
    private static final Duration UNLOCK_TTL = Duration.ofHours(1);

    private final DocumentService documentService;
    private final AccessTokenService tokens;
    private final QRCodeService qrCodes;
    private final RateLimitService rateLimits;
    private final AppProperties properties;
    private final SettingsService settings;

    @GetMapping("/d/{id}")
    public String view(
        @PathVariable UUID id,
        @CookieValue(name = UNLOCK_COOKIE, required = false) String unlockToken,
        HttpServletRequest request,
        HttpServletResponse response,
        Model model
    ) {
        Document document = documentService.requireLive(id);

        // Old long links still open, under the short address (the unlock cookie is scoped to it).
        String shortId = ShortID.encode(id);
        if (!request.getRequestURI().endsWith("/d/" + shortId)) {
            return "redirect:/d/" + shortId;
        }
        noStore(response);

        if (document.isPasswordProtected()
            && !tokens.verify(AccessTokenService.Purpose.UNLOCK, id, unlockToken)) {
            model.addAttribute("documentId", ShortID.encode(id));
            model.addAttribute("filename", document.getOriginalFilename());
            return "document/unlock";
        }

        documentService.registerView(document, ViewLog.Device.of(request.getHeader("User-Agent")));
        model.addAttribute("doc", toView(document));
        model.addAttribute("reportReasons", ReportReason.values());
        model.addAttribute("retentionChoices", settings.retentionChoices());
        return "document/viewer";
    }

    @PostMapping("/d/{id}/unlock")
    public String unlock(
        @PathVariable UUID id,
        @RequestParam(defaultValue = "") String password,
        HttpServletRequest request,
        HttpServletResponse response,
        Model model
    ) {
        Document document = documentService.requireLive(id);

        if (!document.isPasswordProtected()) {
            return "redirect:/d/" + ShortID.encode(id);
        }

        // Ten tries per visitor and link every fifteen minutes; then the page says to wait.
        try {
            rateLimits.consume(RateLimitService.Limit.UNLOCK, ClientIP.of(request) + ':' + id, response);
        } catch (APIException exception) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            model.addAttribute("documentId", ShortID.encode(id));
            model.addAttribute("filename", document.getOriginalFilename());
            model.addAttribute("limited", true);
            return "document/unlock";
        }

        if (!documentService.checkPassword(document, password)) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            model.addAttribute("documentId", ShortID.encode(id));
            model.addAttribute("filename", document.getOriginalFilename());
            model.addAttribute("invalid", true);
            return "document/unlock";
        }

        ResponseCookie cookie = ResponseCookie.from(UNLOCK_COOKIE,
                tokens.issue(AccessTokenService.Purpose.UNLOCK, id, UNLOCK_TTL))
            .httpOnly(true)
            .secure(properties.security().secureCookies())
            .sameSite("Strict")
            .path("/d/" + ShortID.encode(id))
            .maxAge(UNLOCK_TTL)
            .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
        return "redirect:/d/" + ShortID.encode(id);
    }

    @GetMapping("/d/{id}/delete")
    public String deletePage(@PathVariable UUID id, Model model) {
        model.addAttribute("documentId", ShortID.encode(id));
        return "document/delete";
    }

    @GetMapping(path = "/d/{id}/qr.svg", produces = "image/svg+xml")
    public ResponseEntity<String> qr(@PathVariable UUID id) {
        return ResponseEntity.ok()
            .cacheControl(CacheControl.maxAge(Duration.ofDays(1)).cachePublic())
            .body(qrCodes.svg(properties.baseUrlNoSlash() + "/d/" + ShortID.encode(id)));
    }

    private DocumentView toView(Document document) {
        PDFBlob blob = document.getBlob();
        UUID id = document.getId();
        String token = tokens.issue(AccessTokenService.Purpose.FILE, id);
        String fileUrl = document.fileUrl(token);
        boolean edited = document.hasPageEdits();

        return new DocumentView(
            id,
            document.getOriginalFilename(),
            properties.baseUrlNoSlash() + "/d/" + ShortID.encode(id),
            fileUrl,
            fileUrl + "&download=true",
            token,
            document.getCreatedAt(),
            document.getExpiresAt(),
            document.isOneTime(),
            document.isPasswordProtected(),
            document.isEditable(),
            document.getForkedFrom() == null ? null : ShortID.encode(document.getForkedFrom()),
            document.getMarks(),
            document.getViewCount() + 1,
            document.getDownloadCount(),
            blob.getOriginalSize(),
            edited ? document.getPageFileSize() : blob.getSanitizedSize(),
            blob.getOriginalSha256(),
            edited ? document.getPageFileSha256() : blob.getSanitizedSha256(),
            document.pageCount(),
            document.getPageOrder(),
            documentService.report(blob),
            documentService.metadata(blob)
        );
    }

    private static void noStore(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
    }
}
