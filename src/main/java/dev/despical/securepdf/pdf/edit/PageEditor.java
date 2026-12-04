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
import dev.despical.securepdf.common.error.ErrorCode;
import dev.despical.securepdf.pdf.sanitize.PDFSanitizer;
import org.apache.pdfbox.pdfwriter.compress.CompressParameters;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageTree;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Produces a downloadable copy of a sanitized PDF with its pages reordered or
 * removed. Like {@link MetadataEditor}, the stored file is never modified.
 *
 * @author Despical
 * <p>
 * Created at 03.12.2026
 */
@Component
public class PageEditor {

    /**
     * Writes a copy of {@code source} that holds exactly the pages listed in
     * {@code order} (1-based), in that order. Every page may appear once.
     */
    public void writeReordered(Path source, List<Integer> order, OutputStream output) {
        try (PDDocument document = PDFSanitizer.load(source)) {
            reorder(document, order);
            document.save(output, CompressParameters.DEFAULT_COMPRESSION);
        } catch (IOException exception) {
            throw new APIException(HttpStatus.UNPROCESSABLE_CONTENT, ErrorCode.CORRUPTED_PDF);
        }
    }

    /**
     * Keeps exactly the pages listed in {@code order} (1-based), in that order.
     */
    public static void reorder(PDDocument document, List<Integer> order) {
        PDPageTree tree = document.getPages();
        List<PDPage> pages = new ArrayList<>();
        tree.forEach(pages::add);

        validate(order, pages.size());

        pages.forEach(tree::remove);
        order.forEach(number -> tree.add(pages.get(number - 1)));
    }

    private static void validate(List<Integer> order, int pageCount) {
        Set<Integer> seen = new HashSet<>();

        if (order.isEmpty()) {
            throw APIException.badRequest(ErrorCode.VALIDATION);
        }

        for (Integer number : order) {
            if (number == null || number < 1 || number > pageCount || !seen.add(number)) {
                throw APIException.badRequest(ErrorCode.VALIDATION);
            }
        }
    }
}
