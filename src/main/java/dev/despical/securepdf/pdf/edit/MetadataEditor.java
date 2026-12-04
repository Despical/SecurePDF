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
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdfwriter.compress.CompressParameters;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Path;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.TimeZone;

/**
 * Produces downloadable copies of a sanitized PDF with edited or stripped
 * metadata. The stored file itself is never modified, so every visitor of a
 * shared link keeps seeing the same document.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Component
public class MetadataEditor {

    /**
     * Writes a copy of {@code source} whose document information dictionary is
     * replaced by {@code changes}. The XMP packet is dropped because it would
     * otherwise contradict the new values.
     */
    public void writeEdited(Path source, MetadataChanges changes, OutputStream output) {
        try (PDDocument document = PDFSanitizer.load(source)) {
            apply(document, changes);
            document.save(output, CompressParameters.DEFAULT_COMPRESSION);
        } catch (IOException exception) {
            throw new APIException(HttpStatus.UNPROCESSABLE_CONTENT, ErrorCode.CORRUPTED_PDF);
        }
    }

    /**
     * Replaces the document information with {@code changes} and drops the XMP packet.
     */
    public static void apply(PDDocument document, MetadataChanges changes) {
        PDDocumentInformation info = new PDDocumentInformation();
        info.setTitle(blankToNull(changes.title()));
        info.setAuthor(blankToNull(changes.author()));
        info.setSubject(blankToNull(changes.subject()));
        info.setKeywords(blankToNull(changes.keywords()));
        info.setCreator(blankToNull(changes.creator()));
        info.setProducer(blankToNull(changes.producer()));

        if (changes.creationDate() != null) {
            info.setCreationDate(calendar(changes.creationDate()));
        }

        info.setModificationDate(calendar(changes.modificationDate() != null ? changes.modificationDate() : java.time.Instant.now()));
        document.setDocumentInformation(info);
        document.getDocumentCatalog().setMetadata(null);

        String language = blankToNull(changes.language());
        document.getDocumentCatalog().setLanguage(language);
    }

    /**
     * Writes a copy of {@code source} without any descriptive metadata: no
     * information dictionary, no XMP, no file identifier, no language tag.
     */
    public void writeStripped(Path source, OutputStream output) {
        try (PDDocument document = PDFSanitizer.load(source)) {
            strip(document);
            document.save(output, CompressParameters.DEFAULT_COMPRESSION);
        } catch (IOException exception) {
            throw new APIException(HttpStatus.UNPROCESSABLE_CONTENT, ErrorCode.CORRUPTED_PDF);
        }
    }

    /**
     * Removes all descriptive metadata from {@code document}.
     */
    public static void strip(PDDocument document) {
        document.setDocumentInformation(new PDDocumentInformation());
        document.getDocumentCatalog().setMetadata(null);
        document.getDocumentCatalog().getCOSObject().removeItem(COSName.LANG);
        document.getDocumentCatalog().getCOSObject().removeItem(COSName.getPDFName("PieceInfo"));
        document.getDocument().getTrailer().removeItem(COSName.ID);

        document.getPages().forEach(page -> {
            page.getCOSObject().removeItem(COSName.METADATA);
            page.getCOSObject().removeItem(COSName.getPDFName("PieceInfo"));
        });
    }

    private static Calendar calendar(java.time.Instant instant) {
        GregorianCalendar calendar = new GregorianCalendar(TimeZone.getTimeZone("UTC"));
        calendar.setTimeInMillis(instant.toEpochMilli());
        return calendar;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    /**
     * New values for the information dictionary. Blank values remove the key.
     */
    public record MetadataChanges(
        String title,
        String author,
        String subject,
        String keywords,
        String creator,
        String producer,
        String language,
        java.time.Instant creationDate,
        java.time.Instant modificationDate
    ) {
    }
}
