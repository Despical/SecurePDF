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

import dev.despical.securepdf.common.web.ContentSecurityPolicyFilter;
import dev.despical.securepdf.config.AppProperties;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;
import tools.jackson.databind.json.JsonMapper;

import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Model attributes every page needs: the CSP nonce, the active language and
 * the client side translation bundle (every {@code js.*} message key).
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@ControllerAdvice
@RequiredArgsConstructor
public class GlobalModelAdvice {

    private static final String CLIENT_PREFIX = "js.";

    private final JsonMapper jsonMapper;
    private final AppProperties properties;
    private final Map<String, String> clientBundles = new ConcurrentHashMap<>();

    @ModelAttribute("nonce")
    public String nonce(HttpServletRequest request) {
        Object nonce = request.getAttribute(ContentSecurityPolicyFilter.NONCE_ATTRIBUTE);
        return nonce == null ? "" : nonce.toString();
    }

    @ModelAttribute("lang")
    public String lang() {
        return LocaleContextHolder.getLocale().getLanguage().equals("tr") ? "tr" : "en";
    }

    @ModelAttribute("baseUrl")
    public String baseUrl() {
        return properties.baseUrlNoSlash();
    }

    /**
     * Whether uploads are scanned, so pages only promise a scan where one happens.
     */
    @ModelAttribute("antivirus")
    public boolean antivirus() {
        return properties.clamav().enabled();
    }

    @ModelAttribute("currentUri")
    public String currentUri(HttpServletRequest request) {
        // On a forwarded error page, link back to the page that failed instead of /error.
        if (request.getAttribute("jakarta.servlet.error.request_uri") instanceof String original) {
            return original;
        }

        return request.getRequestURI();
    }

    @ModelAttribute("clientMessages")
    public String clientMessages() {
        String lang = lang();
        return clientBundles.computeIfAbsent(lang, this::buildBundle);
    }

    /**
     * The same attributes for views built outside a handler, such as error pages.
     */
    public Map<String, Object> common(HttpServletRequest request) {
        return Map.of(
            "nonce", nonce(request),
            "lang", lang(),
            "baseUrl", baseUrl(),
            "currentUri", currentUri(request),
            "clientMessages", clientMessages()
        );
    }

    private String buildBundle(String lang) {
        ResourceBundle bundle = ResourceBundle.getBundle("i18n/messages", Locale.forLanguageTag(lang), ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
        Map<String, String> messages = new TreeMap<>();

        for (String key : bundle.keySet()) {
            if (key.startsWith(CLIENT_PREFIX)) {
                messages.put(key.substring(CLIENT_PREFIX.length()), bundle.getString(key).replace("''", "'"));
            }
        }

        // Safe to embed in <script type="application/json">.
        return jsonMapper.writeValueAsString(messages)
            .replace("<", "\\u003c")
            .replace(">", "\\u003e")
            .replace("&", "\\u0026");
    }
}
