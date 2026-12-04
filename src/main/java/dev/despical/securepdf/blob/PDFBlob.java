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

package dev.despical.securepdf.blob;

import dev.despical.securepdf.pdf.sanitize.RiskLevel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

import java.time.Instant;

/**
 * Content addressed record of a processed PDF. Several {@code Document}s may
 * share one blob when the same file is uploaded more than once, which lets the
 * pipeline skip scanning and sanitizing entirely for repeated content.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Getter
@Setter
@Entity
@NoArgsConstructor
@Table(name = "pdf_blob")
public class PDFBlob implements Persistable<String> {

    @Id
    @Column(name = "original_sha256", length = 64)
    private String originalSha256;

    @Column(nullable = false, length = 64)
    private String sanitizedSha256;

    @Column(nullable = false, length = 200)
    private String storageKey;

    private long originalSize;

    private long sanitizedSize;

    private int pageCount;

    @Column(nullable = false, length = 10)
    private String pdfVersion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RiskLevel riskLevel;

    private int riskScore;

    private int removedCount;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private String threatReport;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private String metadata;

    @Column(length = 50)
    private String scanEngine;

    private long processingMillis;

    private boolean filePresent = true;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant lastUsedAt;

    private Instant purgedAt;

    @jakarta.persistence.Transient
    private boolean fresh;

    @Override
    public String getId() {
        return originalSha256;
    }

    @Override
    public boolean isNew() {
        return fresh;
    }

    @jakarta.persistence.PostLoad
    @jakarta.persistence.PostPersist
    void markNotNew() {
        this.fresh = false;
    }
}
