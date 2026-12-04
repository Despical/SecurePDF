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
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.UuidGenerator;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * A share link pointing at a sanitized {@link PDFBlob}. Identified by a UUIDv7,
 * which keeps B-tree inserts sequential and the primary key index compact.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Getter
@Setter
@Entity
@NoArgsConstructor
@Table(name = "document")
public class Document {

    @Id
    @GeneratedValue
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    @Column(name = "blob_sha256", nullable = false, length = 64)
    private String blobSha256;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "blob_sha256", insertable = false, updatable = false)
    private PDFBlob blob;

    @Column(nullable = false)
    private String originalFilename;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DocumentStatus status = DocumentStatus.ACTIVE;

    private String passwordHash;

    private boolean oneTime;

    /**
     * Whether visitors may change the pages for everyone; otherwise a change makes them a copy.
     */
    private boolean editable;

    /**
     * The link this one was copied from, when a visitor changed a view only link.
     */
    private UUID forkedFrom;

    /**
     * The pages of the blob a copy started with, comma separated; null for links that are not copies.
     */
    private String basePages;

    /**
     * A copy's marks as JSON, shown to everyone who opens it; null for links that are not copies.
     */
    private String marks;

    @Column(nullable = false, length = 64)
    private String deleteTokenHash;

    @Column(length = 64)
    private String uploaderHash;

    private long viewCount;

    private long downloadCount;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant expiresAt;

    private Instant lastViewedAt;

    private Instant closedAt;

    /**
     * The blob's pages in the order the uploader chose (1-based, comma separated); null when unchanged.
     */
    private String pageOrder;

    /**
     * SHA-256 of the file with the uploader's page order, when there is one.
     */
    @Column(name = "page_file_sha256", length = 64)
    private String pageFileSha256;

    private Long pageFileSize;

    @Version
    private long version;

    public boolean isPasswordProtected() {
        return passwordHash != null;
    }

    public boolean hasPageEdits() {
        return pageFileSha256 != null;
    }

    public List<Integer> pageOrderList() {
        return pageOrder == null || pageOrder.isBlank() ? List.of()
            : Arrays.stream(pageOrder.split(",")).map(Integer::valueOf).toList();
    }

    /**
     * Pages of the blob this link may show: all of them, or for a copy the ones it started with.
     */
    public List<Integer> allowedPages() {
        return basePages == null || basePages.isBlank()
            ? java.util.stream.IntStream.rangeClosed(1, blob.getPageCount()).boxed().toList()
            : Arrays.stream(basePages.split(",")).map(Integer::valueOf).toList();
    }

    /**
     * Pages of the blob shown now, in order.
     */
    public List<Integer> shownPages() {
        return hasPageEdits() ? pageOrderList() : allowedPages();
    }

    /**
     * Storage key of the edited file, null without page edits.
     */
    public String pageFileKey() {
        return hasPageEdits() ? pageFileKey(id, pageFileSha256) : null;
    }

    public static String pageFileKey(UUID id, String sha256) {
        return "pages/" + id + "-" + sha256 + ".pdf";
    }

    /**
     * Changes with the file, so cached copies of an older page order are not reused.
     */
    public String fileVersion() {
        return hasPageEdits() ? pageFileSha256.substring(0, 12) : null;
    }

    /**
     * Address of the PDF for the viewer, with a file token.
     */
    public String fileUrl(String token) {
        String version = fileVersion();
        return "/files/" + id + "?t=" + token + (version == null ? "" : "&v=" + version);
    }

    /**
     * Pages everyone sees: the uploader's selection, or every page of the blob.
     */
    public int pageCount() {
        return hasPageEdits() ? pageOrderList().size() : blob.getPageCount();
    }

    public void close(DocumentStatus newStatus, Instant at) {
        this.status = newStatus;
        this.closedAt = at;
    }
}
