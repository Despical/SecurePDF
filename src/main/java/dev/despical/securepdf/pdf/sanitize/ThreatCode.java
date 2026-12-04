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

package dev.despical.securepdf.pdf.sanitize;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.Locale;

/**
 * Every kind of finding the analyzer can report. {@code removed} tells whether
 * the sanitizer strips the construct from the served copy. The i18n texts live
 * under {@code threat.<code>.title} and {@code threat.<code>.desc}.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Getter
@RequiredArgsConstructor
public enum ThreatCode {

    JAVASCRIPT(Severity.HIGH, true),
    OPEN_ACTION(Severity.MEDIUM, true),
    ADDITIONAL_ACTIONS(Severity.MEDIUM, true),
    LAUNCH_ACTION(Severity.CRITICAL, true),
    EMBEDDED_EXECUTABLE(Severity.CRITICAL, true),
    EMBEDDED_FILE(Severity.MEDIUM, true),
    SUBMIT_FORM(Severity.MEDIUM, true),
    IMPORT_DATA(Severity.MEDIUM, true),
    REMOTE_GOTO(Severity.MEDIUM, true),
    DANGEROUS_URI(Severity.HIGH, true),
    RICH_MEDIA(Severity.MEDIUM, true),
    XFA_FORM(Severity.MEDIUM, true),
    PORTFOLIO(Severity.LOW, true),
    APPENDED_DATA(Severity.MEDIUM, true),
    PREPENDED_DATA(Severity.MEDIUM, true),
    INCREMENTAL_UPDATES(Severity.LOW, true),
    ENCRYPTION_REMOVED(Severity.INFO, true),
    EXTERNAL_LINKS(Severity.INFO, false),
    JBIG2_IMAGES(Severity.LOW, false),
    SIGNATURE_INVALIDATED(Severity.INFO, false),
    INTERACTIVE_FORM(Severity.INFO, false);

    private final Severity severity;
    private final boolean removed;

    public String key() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
}
