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

package dev.despical.securepdf.pdf.edit;

import dev.despical.securepdf.common.error.APIException;
import dev.despical.securepdf.support.SamplePDFs;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * @author Despical
 * <p>
 * Created at 03.12.2026
 */
class PageEditorTest {

    private final PageEditor editor = new PageEditor();

    @TempDir
    Path directory;

    @Test
    void reordersAndDropsPages() throws IOException {
        Path source = write(SamplePDFs.pages(4));
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        editor.writeReordered(source, List.of(3, 1, 4), output);

        assertThat(pageTexts(output.toByteArray())).containsExactly("Page 3", "Page 1", "Page 4");
    }

    @Test
    void refusesInvalidOrders() throws IOException {
        Path source = write(SamplePDFs.pages(3));

        for (List<Integer> order : List.of(List.<Integer>of(), List.of(1, 1), List.of(0), List.of(4), Arrays.asList(1, null))) {
            assertThatThrownBy(() -> editor.writeReordered(source, order, new ByteArrayOutputStream()))
                .as("order %s", order)
                .isInstanceOf(APIException.class);
        }
    }

    private Path write(byte[] bytes) throws IOException {
        Path file = directory.resolve("source.pdf");
        Files.write(file, bytes);
        return file;
    }

    private static List<String> pageTexts(byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDFTextStripper stripper = new PDFTextStripper();
            List<String> texts = new ArrayList<>();

            for (int page = 1; page <= document.getNumberOfPages(); page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                texts.add(stripper.getText(document).strip());
            }

            return texts;
        }
    }
}
