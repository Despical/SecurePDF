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

package dev.despical.securepdf.support;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary;
import org.apache.pdfbox.pdmodel.PDEmbeddedFilesNameTreeNode;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification;
import org.apache.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionJavaScript;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionLaunch;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * Builds small PDFs in memory so tests need no binary fixtures.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
public final class SamplePDFs {

    private SamplePDFs() {
    }

    /**
     * A one page document with text and metadata, nothing active.
     */
    public static byte[] clean() {
        return pages(1);
    }

    /**
     * A clean document whose bytes differ from every other call, so it never
     * shares a stored file with another test.
     */
    public static byte[] unique() {
        return pages(1, java.util.UUID.randomUUID().toString());
    }

    public static byte[] pages(int count) {
        return pages(count, "Page");
    }

    private static byte[] pages(int count, String label) {
        try (PDDocument document = new PDDocument()) {
            for (int i = 0; i < count; i++) {
                PDPage page = new PDPage(PDRectangle.A4);
                document.addPage(page);
                writeText(document, page, label + " " + (i + 1));
            }

            document.getDocumentInformation().setTitle("Meeting notes");
            document.getDocumentInformation().setAuthor("Despical");
            return save(document);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * A one page document with a link written without a scheme and one with a dangerous scheme.
     */
    public static byte[] linksWithoutScheme() {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            writeText(document, page, "See the companion site");

            PDActionURI web = new PDActionURI();
            web.setURI("www.example.com/book");
            PDAnnotationLink webLink = new PDAnnotationLink();
            webLink.setRectangle(new PDRectangle(72, 600, 200, 20));
            webLink.setAction(web);

            PDActionURI script = new PDActionURI();
            script.setURI("javascript:alert(1)");
            PDAnnotationLink scriptLink = new PDAnnotationLink();
            scriptLink.setRectangle(new PDRectangle(72, 560, 200, 20));
            scriptLink.setAction(script);

            page.setAnnotations(List.of(webLink, scriptLink));

            return save(document);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * A document that runs JavaScript on open, launches a program, carries an
     * embedded executable and links to a website.
     */
    public static byte[] malicious() {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            writeText(document, page, "Quarterly invoice");

            document.getDocumentCatalog().setOpenAction(new PDActionJavaScript("app.alert('hi');"));

            PDActionLaunch launch = new PDActionLaunch();
            PDComplexFileSpecification launchFile = new PDComplexFileSpecification();
            launchFile.setFile("cmd.exe");
            launch.setFile(launchFile);
            PDAnnotationLink launchLink = new PDAnnotationLink();
            launchLink.setRectangle(new PDRectangle(72, 600, 200, 20));
            launchLink.setAction(launch);

            PDActionURI uri = new PDActionURI();
            uri.setURI("https://example.com/login");
            PDAnnotationLink webLink = new PDAnnotationLink();
            webLink.setRectangle(new PDRectangle(72, 560, 200, 20));
            webLink.setAction(uri);

            page.setAnnotations(List.of(launchLink, webLink));

            byte[] payload = "MZ fake executable".getBytes(StandardCharsets.US_ASCII);
            PDEmbeddedFile embedded = new PDEmbeddedFile(document, new ByteArrayInputStream(payload));
            embedded.setSize(payload.length);
            PDComplexFileSpecification spec = new PDComplexFileSpecification();
            spec.setFile("a.exe");
            spec.setEmbeddedFile(embedded);
            PDEmbeddedFilesNameTreeNode tree = new PDEmbeddedFilesNameTreeNode();
            tree.setNames(Map.of("a.exe", spec));
            PDDocumentNameDictionary names = new PDDocumentNameDictionary(document.getDocumentCatalog());
            names.setEmbeddedFiles(tree);
            document.getDocumentCatalog().setNames(names);

            return save(document);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static void writeText(PDDocument document, PDPage page, String text) throws IOException {
        try (PDPageContentStream content = new PDPageContentStream(document, page)) {
            content.beginText();
            content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 18);
            content.newLineAtOffset(72, 760);
            content.showText(text);
            content.endText();
        }
    }

    private static byte[] save(PDDocument document) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        document.save(out);
        return out.toByteArray();
    }
}
