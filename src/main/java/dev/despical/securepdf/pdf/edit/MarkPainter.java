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

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.blend.BlendMode;
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;

import java.awt.Color;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Draws a reader's highlights into the pages of a downloaded copy, so they
 * look the same in any PDF reader as in the viewer.
 *
 * <p>Rectangles come from the viewer as fractions of the page as it is shown
 * without extra rotation (the page's own {@code /Rotate} applied, the
 * viewer's rotation not), with the origin at the top left.
 *
 * @author Despical
 * <p>
 * Created at 03.12.2026
 */
public final class MarkPainter {

    private MarkPainter() {
    }

    /**
     * Paints {@code marks} onto the pages of {@code document}, which must still
     * be in its original page order.
     */
    public static void paint(PDDocument document, List<Mark> marks) throws IOException {
        Map<Integer, List<Mark>> byPage = new TreeMap<>();

        for (Mark mark : marks) {
            if (mark.page() >= 1 && mark.page() <= document.getNumberOfPages()) {
                byPage.computeIfAbsent(mark.page(), _ -> new java.util.ArrayList<>()).add(mark);
            }
        }

        for (Map.Entry<Integer, List<Mark>> entry : byPage.entrySet()) {
            PDPage page = document.getPage(entry.getKey() - 1);
            // Only text on light paper needs the white underlay; on a dark background the colour darkens instead.
            List<Mark> textMarks = entry.getValue().stream().filter(mark -> mark.style() == Style.TEXT && !mark.onDark()).toList();

            // Blending needs paper to blend with, and a PDF page has none: under the content,
            // white is laid where text gets its colour, so the paper there stays white.
            if (!textMarks.isEmpty()) {
                try (PDPageContentStream under = new PDPageContentStream(document, page,
                    PDPageContentStream.AppendMode.PREPEND, true, false)) {
                    // Saved and restored, so the page's own content still starts from the default state.
                    under.saveGraphicsState();
                    under.setNonStrokingColor(Color.WHITE);

                    for (Mark mark : textMarks) {
                        for (Rect rect : mark.rects()) {
                            PDRectangle box = toUserSpace(page, rect);
                            under.addRect(box.getLowerLeftX(), box.getLowerLeftY(), box.getWidth(), box.getHeight());
                        }
                    }

                    under.fill();
                    under.restoreGraphicsState();
                }
            }

            try (PDPageContentStream stream = new PDPageContentStream(document, page,
                PDPageContentStream.AppendMode.APPEND, true, true)) {
                for (Mark mark : entry.getValue()) {
                    paint(stream, page, mark);
                }
            }
        }
    }

    private static void paint(PDPageContentStream stream, PDPage page, Mark mark) throws IOException {
        PDExtendedGraphicsState state = new PDExtendedGraphicsState();
        // Multiply tints the paper and keeps the ink; lighten turns dark ink into the colour, and
        // darken does the same for light ink on a dark background, which stays dark.
        state.setBlendMode(switch (mark.style()) {
            case TEXT -> mark.onDark() ? BlendMode.DARKEN : BlendMode.LIGHTEN;
            case HIGHLIGHT -> BlendMode.MULTIPLY;
            default -> BlendMode.NORMAL;
        });
        // The same strength as in the viewer (#rrggbb66).
        state.setNonStrokingAlphaConstant(mark.style() == Style.HIGHLIGHT ? 0.4f : 1f);

        stream.saveGraphicsState();
        stream.setGraphicsStateParameters(state);
        stream.setNonStrokingColor(mark.color());

        for (Rect rect : mark.rects()) {
            Rect shape = switch (mark.style()) {
                case UNDERLINE -> new Rect(rect.x(), rect.y() + rect.h() * 0.9, rect.w(), rect.h() * 0.1);
                case STRIKE -> new Rect(rect.x(), rect.y() + rect.h() * 0.47, rect.w(), rect.h() * 0.1);
                default -> rect;
            };
            PDRectangle box = toUserSpace(page, shape);
            stream.addRect(box.getLowerLeftX(), box.getLowerLeftY(), box.getWidth(), box.getHeight());
        }

        stream.fill();
        stream.restoreGraphicsState();
    }

    /**
     * Maps a rectangle given as fractions of the shown page (top left origin)
     * to PDF user space, undoing the page's own rotation.
     */
    static PDRectangle toUserSpace(PDPage page, Rect rect) {
        PDRectangle crop = page.getCropBox();
        int rotation = Math.floorMod(page.getRotation(), 360);

        double[] first = unrotate(rect.x(), rect.y(), rotation);
        double[] second = unrotate(rect.x() + rect.w(), rect.y() + rect.h(), rotation);

        double left = Math.min(first[0], second[0]);
        double right = Math.max(first[0], second[0]);
        double top = Math.min(first[1], second[1]);
        double bottom = Math.max(first[1], second[1]);

        float x = (float) (crop.getLowerLeftX() + left * crop.getWidth());
        float y = (float) (crop.getLowerLeftY() + (1 - bottom) * crop.getHeight());
        return new PDRectangle(x, y, (float) ((right - left) * crop.getWidth()), (float) ((bottom - top) * crop.getHeight()));
    }

    /**
     * A point on the shown page, as a point on the page before its {@code /Rotate} (top left origin).
     */
    private static double[] unrotate(double u, double v, int rotation) {
        return switch (rotation) {
            case 90 -> new double[] {v, 1 - u};
            case 180 -> new double[] {1 - u, 1 - v};
            case 270 -> new double[] {1 - v, u};
            default -> new double[] {u, v};
        };
    }

    public enum Style {
        HIGHLIGHT, TEXT, UNDERLINE, STRIKE
    }

    /**
     * @param x left edge, from 0 to 1
     * @param y top edge, from 0 to 1
     * @param w width, from 0 to 1
     * @param h height, from 0 to 1
     */
    public record Rect(double x, double y, double w, double h) {
    }

    /**
     * @param page  1-based, in the original order
     * @param style how it is drawn
     * @param color its colour
     * @param rects  the areas it covers
     * @param onDark for {@link Style#TEXT}: the text is light on a dark background, so the colour
     *               goes onto the light letters instead of the dark ones
     */
    public record Mark(int page, Style style, Color color, List<Rect> rects, boolean onDark) {
    }
}
