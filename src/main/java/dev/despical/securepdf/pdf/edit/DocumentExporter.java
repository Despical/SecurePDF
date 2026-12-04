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
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Path;
import java.util.List;

/**
 * Writes a copy with a reader's changes in one pass: highlights first (they
 * use the original page numbers), then the page order, then the metadata.
 *
 * @author Despical
 * <p>
 * Created at 03.12.2026
 */
@Component
public class DocumentExporter {

    /**
     * @param marks         highlights to draw, may be empty
     * @param pages         pages to keep in order, or {@code null} for all
     * @param metadata      new metadata, or {@code null} to keep the file's own
     * @param stripMetadata remove all metadata instead
     */
    public void write(
        Path source,
        List<MarkPainter.Mark> marks,
        List<Integer> pages,
        MetadataEditor.MetadataChanges metadata,
        boolean stripMetadata,
        OutputStream output
    ) {
        try (PDDocument document = PDFSanitizer.load(source)) {
            if (!marks.isEmpty()) {
                MarkPainter.paint(document, marks);
            }

            if (pages != null) {
                PageEditor.reorder(document, pages);
            }

            if (stripMetadata) {
                MetadataEditor.strip(document);
            } else if (metadata != null) {
                MetadataEditor.apply(document, metadata);
            }

            document.save(output, CompressParameters.DEFAULT_COMPRESSION);
        } catch (IOException exception) {
            throw new APIException(HttpStatus.UNPROCESSABLE_CONTENT, ErrorCode.CORRUPTED_PDF);
        }
    }
}
