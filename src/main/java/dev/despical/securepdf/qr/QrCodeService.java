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

package dev.despical.securepdf.qr;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * Renders QR codes as compact SVG paths, used for share links and for TOTP
 * enrollment. Colors come from {@code currentColor} so they follow the theme.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Service
public class QrCodeService {

    private static final int QUIET_ZONE = 2;

    public String svg(String content) {
        BitMatrix matrix;

        try {
            matrix = new QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, Map.of(
                EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M,
                EncodeHintType.MARGIN, 0,
                EncodeHintType.CHARACTER_SET, "UTF-8"
            ));
        } catch (WriterException exception) {
            throw new IllegalArgumentException("Content cannot be encoded as a QR code", exception);
        }

        int size = matrix.getWidth();
        int view = size + QUIET_ZONE * 2;
        StringBuilder path = new StringBuilder(size * size);

        for (int y = 0; y < size; y++) {
            int x = 0;

            while (x < size) {
                if (!matrix.get(x, y)) {
                    x++;
                    continue;
                }

                int start = x;

                while (x < size && matrix.get(x, y)) {
                    x++;
                }

                path.append('M').append(start + QUIET_ZONE).append(' ').append(y + QUIET_ZONE)
                    .append('h').append(x - start).append("v1h-").append(x - start).append('z');
            }
        }

        return """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %d %d" shape-rendering="crispEdges" role="img">\
            <rect width="100%%" height="100%%" fill="#fff"/><path fill="#0b1220" d="%s"/></svg>"""
            .formatted(view, view, path);
    }
}
