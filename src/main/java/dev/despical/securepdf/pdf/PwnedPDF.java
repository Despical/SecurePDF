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

package dev.despical.securepdf.pdf;

import dev.despical.securepdf.config.AppProperties;
import lombok.RequiredArgsConstructor;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDBorderStyleDictionary;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The "fake virus" from the pwned page: a one page PDF that pretends to hack
 * you and then explains what a real one could have done. It holds nothing but
 * text, a link and an action that opens the pwned page when the file opens:
 * the same trick a real one uses to call home, which SecurePDF takes out.
 *
 * @author Despical
 * <p>
 * Created at 04.12.2026
 */
@Component
@RequiredArgsConstructor
public class PwnedPDF {

    private static final String FONT = "/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf";
    private static final Color BACKGROUND = new Color(0x0b0e16);
    private static final Color GREEN = new Color(0x22c55e);
    private static final Color RED = new Color(0xef4444);
    private static final Color CYAN = new Color(0x22d3ee);
    private static final Color WHITE = new Color(0xf4f5f7);
    private static final Color GREY = new Color(0x9aa3b2);
    private static final Color BRAND = new Color(0x10b981);
    private static final int LINES = 7;

    private final MessageSource messages;
    private final AppProperties properties;
    private final Map<String, byte[]> cache = new ConcurrentHashMap<>();

    /**
     * The PDF in {@code locale}'s language (English or Turkish).
     */
    public byte[] bytes(Locale locale) {
        Locale language = "tr".equals(locale.getLanguage()) ? Locale.forLanguageTag("tr") : Locale.ENGLISH;
        return cache.computeIfAbsent(language.getLanguage(), _ -> build(language)).clone();
    }

    public String filename(Locale locale) {
        return messages.getMessage("pwned.pdf.filename", null, locale);
    }

    private byte[] build(Locale locale) {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);

            PDFont text;
            try (InputStream font = PwnedPDF.class.getResourceAsStream(FONT)) {
                text = PDType0Font.load(document, font);
            }
            PDFont bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            PDFont mono = new PDType1Font(Standard14Fonts.FontName.COURIER_BOLD);

            float width = page.getMediaBox().getWidth();
            float height = page.getMediaBox().getHeight();
            float margin = 56;
            String site = properties.baseUrlNoSlash() + "/pwned";

            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.setNonStrokingColor(BACKGROUND);
                content.addRect(0, 0, width, height);
                content.fill();

                // The "attack", one line at a time, each ending in a green [OK].
                float y = height - 80;
                write(content, mono, 11, GREY, margin, y, "C:\\Users\\you> open " + message(locale, "pwned.pdf.file"));
                y -= 26;

                for (int index = 1; index <= LINES; index++) {
                    String line = "> " + message(locale, "pwned.pdf.line" + index);
                    write(content, text, 12, GREEN, margin, y, line);
                    float end = margin + text.getStringWidth(line) / 1000 * 12 + 6;
                    float ok = width - margin - mono.getStringWidth("[OK]") / 1000 * 12;
                    StringBuilder dots = new StringBuilder();
                    while (end + mono.getStringWidth(dots + ". ") / 1000 * 12 < ok - 6) {
                        dots.append(". ");
                    }
                    write(content, mono, 12, new Color(0x166534), end, y, dots.toString());
                    write(content, mono, 12, GREEN, ok, y, "[OK]");
                    y -= 20;
                }

                // The punchline, with a cheap glitch: the same words in cyan and red, a little apart.
                y -= 70;
                centered(content, bold, 58, CYAN, width, y + 2, "YOU'VE BEEN", -3);
                centered(content, bold, 58, RED, width, y, "YOU'VE BEEN", 0);
                y -= 108;
                centered(content, bold, 120, CYAN, width, y + 3, "PWNED", -4);
                centered(content, bold, 120, RED, width, y, "PWNED", 0);

                y -= 62;
                centered(content, text, 24, WHITE, width, y, message(locale, "pwned.pdf.kidding"), 0);

                y -= 40;
                for (String line : wrap(text, 12.5f, message(locale, "pwned.pdf.text"), width - margin * 2)) {
                    centered(content, text, 12.5f, GREY, width, y, line, 0);
                    y -= 19;
                }

                // A box with the way out.
                y -= 26;
                float boxHeight = 74;
                content.setStrokingColor(BRAND);
                content.setLineWidth(1.2f);
                content.addRect(margin, y - boxHeight, width - margin * 2, boxHeight);
                content.stroke();
                centered(content, text, 13, WHITE, width, y - 28, message(locale, "pwned.pdf.cta"), 0);
                centered(content, bold, 15, BRAND, width, y - 52, site.replaceFirst("^https?://", ""), 0);

                PDAnnotationLink link = new PDAnnotationLink();
                link.setRectangle(new PDRectangle(margin, y - boxHeight, width - margin * 2, boxHeight));
                PDBorderStyleDictionary border = new PDBorderStyleDictionary();
                border.setWidth(0);
                link.setBorderStyle(border);
                PDActionURI action = new PDActionURI();
                action.setURI(site);
                link.setAction(action);
                page.getAnnotations().add(link);

                float footer = 52;
                for (String line : wrap(text, 9, message(locale, "pwned.pdf.footer"), width - margin * 2)) {
                    centered(content, text, 9, new Color(0x5b6474), width, footer, line, 0);
                    footer -= 13;
                }
            }

            PDDocumentInformation info = new PDDocumentInformation();
            info.setTitle("YOU'VE BEEN PWNED");
            info.setCreator("SecurePDF");
            document.setDocumentInformation(info);
            document.getDocumentCatalog().setLanguage(locale.getLanguage());
            // Readers that follow actions on open show the page about what just happened.
            PDActionURI open = new PDActionURI();
            open.setURI(properties.baseUrlNoSlash() + "/pwned");
            document.getDocumentCatalog().setOpenAction(open);
            document.save(output);
            return output.toByteArray();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private String message(Locale locale, String key) {
        return messages.getMessage(key, null, locale);
    }

    private static void write(
        PDPageContentStream content,
        PDFont font,
        float size,
        Color color,
        float x,
        float y,
        String value
    )
        throws IOException {
        content.beginText();
        content.setFont(font, size);
        content.setNonStrokingColor(color);
        content.newLineAtOffset(x, y);
        content.showText(value);
        content.endText();
    }

    private static void centered(
        PDPageContentStream content,
        PDFont font,
        float size,
        Color color,
        float pageWidth,
        float y,
        String value,
        float shift
    ) throws IOException {
        float textWidth = font.getStringWidth(value) / 1000 * size;
        write(content, font, size, color, (pageWidth - textWidth) / 2 + shift, y, value);
    }

    private static List<String> wrap(PDFont font, float size, String value, float maxWidth) throws IOException {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();

        for (String word : value.split("\\s+")) {
            String candidate = line.isEmpty() ? word : line + " " + word;

            if (font.getStringWidth(candidate) / 1000 * size > maxWidth && !line.isEmpty()) {
                lines.add(line.toString());
                line = new StringBuilder(word);
            } else {
                line = new StringBuilder(candidate);
            }
        }

        if (!line.isEmpty()) {
            lines.add(line.toString());
        }

        return lines;
    }
}
