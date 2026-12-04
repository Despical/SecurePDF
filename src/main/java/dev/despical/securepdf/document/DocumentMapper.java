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
import dev.despical.securepdf.document.api.request.MetadataUpdateRequest;
import dev.despical.securepdf.document.api.response.DocumentStatusResponse;
import dev.despical.securepdf.document.api.response.UploadResponse;
import dev.despical.securepdf.pdf.edit.MetadataEditor;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/**
 * MapStruct mappings between document entities and their API shapes.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Mapper
public interface DocumentMapper {

    @Mapping(target = "id", source = "document.id")
    @Mapping(target = "url", expression = "java(baseUrl + \"/d/\" + dev.despical.securepdf.common.ShortID.encode(document.getId()))")
    @Mapping(target = "deleteUrl", expression = "java(baseUrl + \"/d/\" + dev.despical.securepdf.common.ShortID.encode(document.getId()) + \"/delete#\" + deleteToken)")
    @Mapping(target = "deleteToken", source = "deleteToken")
    @Mapping(target = "expiresAt", source = "document.expiresAt")
    @Mapping(target = "oneTime", source = "document.oneTime")
    @Mapping(target = "passwordProtected", source = "document.passwordProtected")
    @Mapping(target = "deduplicated", source = "deduplicated")
    @Mapping(target = "riskLevel", source = "blob.riskLevel")
    @Mapping(target = "riskScore", source = "blob.riskScore")
    @Mapping(target = "removedCount", source = "blob.removedCount")
    @Mapping(target = "pageCount", source = "blob.pageCount")
    @Mapping(target = "size", source = "blob.sanitizedSize")
    UploadResponse toUploadResponse(
        Document document,
        PDFBlob blob,
        String deleteToken,
        boolean deduplicated,
        String baseUrl
    );

    DocumentStatusResponse toStatusResponse(Document document);

    MetadataEditor.MetadataChanges toChanges(MetadataUpdateRequest request);
}
