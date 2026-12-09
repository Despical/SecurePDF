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

import dev.despical.securepdf.common.error.APIException;
import dev.despical.securepdf.common.error.ErrorCode;
import dev.despical.securepdf.support.SamplePDFs;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
class PDFSanitizerTest {

    private final PDFSanitizer sanitizer = new PDFSanitizer();

    @TempDir
    Path dir;

    @Test
    void cleanDocumentHasNoRemovals() throws IOException {
        PDFSanitizer.Result result = run(SamplePDFs.clean(), 100);
        ThreatReport report = result.toReport(null);

        assertThat(report.level()).isEqualTo(RiskLevel.CLEAN);
        assertThat(report.removedCount()).isZero();
        assertThat(result.metadata().title()).isEqualTo("Meeting notes");
        assertThat(result.metadata().pageCount()).isEqualTo(1);
    }

    @Test
    void maliciousDocumentIsDisarmed() throws IOException {
        PDFSanitizer.Result result = run(SamplePDFs.malicious(), 100);
        ThreatReport report = result.toReport(null);

        Set<ThreatCode> codes = report.findings().stream()
            .map(ThreatReport.Finding::code)
            .collect(Collectors.toSet());

        assertThat(codes).contains(ThreatCode.JAVASCRIPT, ThreatCode.LAUNCH_ACTION, ThreatCode.EMBEDDED_EXECUTABLE,
            ThreatCode.EXTERNAL_LINKS);
        assertThat(report.level()).isEqualTo(RiskLevel.DANGEROUS);
        assertThat(report.removedCount()).isGreaterThanOrEqualTo(3);

        // The sanitized copy must not contain any of the active constructs.
        String raw = new String(Files.readAllBytes(dir.resolve("out.pdf")), StandardCharsets.ISO_8859_1);
        assertThat(raw).doesNotContain("/JavaScript", "/Launch", "/EmbeddedFiles", "cmd.exe");

        try (PDDocument document = Loader.loadPDF(dir.resolve("out.pdf").toFile())) {
            assertThat(document.getNumberOfPages()).isEqualTo(1);
            assertThat(document.getDocumentCatalog().getOpenAction()).isNull();
        }
    }

    @Test
    void linkWithoutSchemeIsKeptAsWebLinkAndScriptLinkIsRemoved() throws IOException {
        PDFSanitizer.Result result = run(SamplePDFs.linksWithoutScheme(), 100);
        ThreatReport report = result.toReport(null);

        Set<ThreatCode> codes = report.findings().stream()
            .map(ThreatReport.Finding::code)
            .collect(Collectors.toSet());

        assertThat(codes).contains(ThreatCode.EXTERNAL_LINKS, ThreatCode.DANGEROUS_URI);
        assertThat(report.removedCount()).isEqualTo(1);

        try (PDDocument document = Loader.loadPDF(dir.resolve("out.pdf").toFile())) {
            List<String> uris = document.getPage(0).getAnnotations().stream()
                .filter(PDAnnotationLink.class::isInstance)
                .map(annotation -> ((PDAnnotationLink) annotation).getAction())
                .filter(PDActionURI.class::isInstance)
                .map(action -> ((PDActionURI) action).getURI())
                .toList();

            assertThat(uris).containsExactly("https://www.example.com/book");
        }
    }

    @Test
    void rejectsFilesThatAreNotPdf() throws IOException {
        Path input = dir.resolve("in.pdf");
        Files.writeString(input, "hello, this is plain text");

        assertThatThrownBy(() -> sanitizer.sanitize(input, dir.resolve("out.pdf"), 100))
            .isInstanceOfSatisfying(APIException.class, e -> assertThat(e.getCode()).isEqualTo(ErrorCode.NOT_A_PDF));
    }

    @Test
    void rejectsTooManyPages() throws IOException {
        Path input = dir.resolve("in.pdf");
        Files.write(input, SamplePDFs.pages(3));

        assertThatThrownBy(() -> sanitizer.sanitize(input, dir.resolve("out.pdf"), 2))
            .isInstanceOfSatisfying(APIException.class, e -> assertThat(e.getCode()).isEqualTo(ErrorCode.TOO_MANY_PAGES));
    }

    private PDFSanitizer.Result run(byte[] pdf, int maxPages) throws IOException {
        Path input = dir.resolve("in.pdf");
        Files.write(input, pdf);
        return sanitizer.sanitize(input, dir.resolve("out.pdf"), maxPages);
    }
}
