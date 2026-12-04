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

package dev.despical.securepdf.document;

import dev.despical.securepdf.blob.PDFBlob;
import dev.despical.securepdf.common.Hashing;
import dev.despical.securepdf.common.error.APIException;
import dev.despical.securepdf.common.error.ErrorCode;
import dev.despical.securepdf.pdf.edit.PageEditor;
import dev.despical.securepdf.storage.StorageService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Page removal and reordering by the uploader. The result replaces the PDF
 * for everyone with the link; the stored blob itself is never changed, so a
 * reset brings every page back.
 *
 * @author Despical
 * <p>
 * Created at 04.12.2026
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PageLayoutService {

    private final DocumentService documentService;
    private final DocumentRepository documents;
    private final StorageService storage;
    private final PageEditor pageEditor;

    /**
     * Keeps exactly {@code pages} of the uploaded file (1-based, in this
     * order) for everyone. The original order resets the layout.
     */
    @Transactional
    public Layout save(UUID id, String deleteToken, List<Integer> pages) {
        return save(documentService.requireUploader(id, deleteToken), pages);
    }

    /**
     * A visitor's change: on an editable link it applies for everyone; on a view only link it goes into a
     * copy of their own, and the original stays as it is. Visitors only see the pages the link shows, so
     * they can drop and move those but not bring removed ones back.
     */
    @Transactional
    public VisitorEdit saveAsVisitor(UUID id, String accessToken, List<Integer> pages, HttpServletRequest request) {
        Document document = documentService.requireVisitor(id, accessToken);

        if (pages.isEmpty() || !document.shownPages().containsAll(pages)) {
            throw APIException.badRequest(ErrorCode.VALIDATION);
        }

        if (document.isEditable()) {
            return new VisitorEdit(save(document, pages), null);
        }

        DocumentService.Fork fork = documentService.fork(document, request);
        return new VisitorEdit(save(fork.document(), pages), fork);
    }

    /**
     * A copy a visitor asked for: their marks, and optionally the pages they kept, on a new link of their
     * own. It works on any link the visitor could open, editable or not.
     *
     * @param pages     pages of the uploaded file to keep, or null for the pages the link shows
     * @param marksJson the copy's marks, already checked
     */
    @Transactional
    public VisitorEdit fork(
        UUID id,
        String accessToken,
        List<Integer> pages,
        String marksJson,
        HttpServletRequest request
    ) {
        Document document = documentService.requireVisitor(id, accessToken);
        List<Integer> keep = pages == null ? document.shownPages() : pages;

        if (keep.isEmpty() || keep.stream().distinct().count() != keep.size()
            || !document.shownPages().containsAll(keep)) {
            throw APIException.badRequest(ErrorCode.VALIDATION);
        }

        DocumentService.Fork fork = documentService.fork(document, request);
        fork.document().setMarks(marksJson);
        return new VisitorEdit(save(fork.document(), keep), fork);
    }

    private Layout save(Document document, List<Integer> pages) {
        UUID id = document.getId();
        PDFBlob blob = document.getBlob();

        if (pages.isEmpty() || !document.allowedPages().containsAll(pages)) {
            throw APIException.badRequest(ErrorCode.VALIDATION);
        }

        if (!blob.isFilePresent()) {
            throw APIException.gone();
        }

        if (pages.equals(IntStream.rangeClosed(1, blob.getPageCount()).boxed().toList())) {
            return reset(document);
        }

        Path temp = null;

        try {
            temp = storage.createTempFile(".pages");
            MessageDigest digest = Hashing.sha256Digest();

            try (OutputStream output = new DigestOutputStream(Files.newOutputStream(temp), digest)) {
                pageEditor.writeReordered(storage.resolve(blob.getStorageKey()), pages, output);
            }

            String sha256 = Hashing.hex(digest.digest());
            long size = Files.size(temp);
            storage.store(Document.pageFileKey(id, sha256), temp);
            temp = null;

            String previous = document.pageFileKey();
            document.setPageOrder(pages.stream().map(String::valueOf).collect(Collectors.joining(",")));
            document.setPageFileSha256(sha256);
            document.setPageFileSize(size);

            if (previous != null && !previous.equals(document.pageFileKey())) {
                deleteAfterCommit(previous);
            }

            return Layout.of(document);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        } finally {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                    // The storage sweeps stale temporary files.
                }
            }
        }
    }

    /**
     * Brings every page back, in the uploaded order.
     */
    @Transactional
    public Layout reset(UUID id, String deleteToken) {
        return reset(documentService.requireUploader(id, deleteToken));
    }

    /**
     * Removes the edited file of a link that was deleted or expired.
     */
    @Transactional
    public void discard(Document document) {
        String key = document.pageFileKey();
        clear(document);

        if (key != null) {
            deleteAfterCommit(key);
        }
    }

    private Layout reset(Document document) {
        // A copy goes back to the pages it started with, not to the whole file.
        if (document.getBasePages() != null && !document.allowedPages().equals(fullRange(document))) {
            return save(document, document.allowedPages());
        }

        discard(document);
        return Layout.of(document);
    }

    private static List<Integer> fullRange(Document document) {
        return IntStream.rangeClosed(1, document.getBlob().getPageCount()).boxed().toList();
    }

    private static void clear(Document document) {
        document.setPageOrder(null);
        document.setPageFileSha256(null);
        document.setPageFileSize(null);
    }

    private void deleteAfterCommit(String key) {
        Runnable delete = () -> {
            try {
                storage.delete(key);
            } catch (IOException exception) {
                log.warn("Could not delete {}", key, exception);
            }
        };

        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    delete.run();
                }
            });
        } else {
            delete.run();
        }
    }

    /**
     * The pages a link shows after a change.
     *
     * @param pages     pages of the uploaded file in their order, empty when unchanged
     * @param pageCount number of pages shown
     * @param sha256    SHA-256 of the file now shared
     * @param size      its size in bytes
     */
    /**
     * @param fork the visitor's new copy, or null when the change applied to the link itself
     */
    public record VisitorEdit(Layout layout, DocumentService.Fork fork) {
    }

    public record Layout(Document document, List<Integer> pages, int pageCount, String sha256, long size) {

        static Layout of(Document document) {
            boolean edited = document.hasPageEdits();
            PDFBlob blob = document.getBlob();
            return new Layout(document, document.pageOrderList(), document.pageCount(),
                edited ? document.getPageFileSha256() : blob.getSanitizedSha256(),
                edited ? document.getPageFileSize() : blob.getSanitizedSize());
        }
    }
}
