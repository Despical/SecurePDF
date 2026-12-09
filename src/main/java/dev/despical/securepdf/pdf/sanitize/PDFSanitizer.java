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

package dev.despical.securepdf.pdf.sanitize;

import dev.despical.securepdf.common.error.APIException;
import dev.despical.securepdf.common.error.ErrorCode;
import dev.despical.securepdf.pdf.edit.PDFMetadata;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.io.RandomAccessReadBufferedFile;
import org.apache.pdfbox.pdfwriter.compress.CompressParameters;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentCatalog;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm;
import org.apache.pdfbox.pdmodel.interactive.form.PDField;
import org.apache.pdfbox.pdmodel.interactive.form.PDSignatureField;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Content Disarm and Reconstruction for PDF files.
 *
 * <p>The original file is parsed with PDFBox, every active or dangerous
 * construct is recorded and neutralized, and a brand new file is written from
 * the object graph. Anything that is not reachable from the trailer (hidden
 * revisions, appended payloads, polyglot prefixes) simply does not make it into
 * the output.
 *
 * <p>Removed: JavaScript (document, page, field and annotation level), open
 * actions, additional actions, launch / submit / import / remote go-to actions,
 * non web URIs, embedded files and attachments, rich media, XFA, portfolios,
 * encryption. Kept but reported: web links, JBIG2 images, form fields.
 *
 * <p>This class is thread safe, every call works on its own document.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Component
public class PDFSanitizer {

    private static final int SAMPLE_LIMIT = 8;
    private static final int METADATA_VALUE_LIMIT = 500;
    private static final int XMP_LIMIT = 32 * 1024;

    private static final Set<String> EXECUTABLE_EXTENSIONS = Set.of(
        "exe", "dll", "scr", "bat", "cmd", "com", "cpl", "js", "jse", "vbs", "vbe", "wsf", "wsh", "ps1", "psm1",
        "msi", "msp", "jar", "lnk", "hta", "sh", "apk", "app", "dmg", "iso", "img", "docm", "xlsm", "pptm",
        "reg", "pif", "elf", "bin", "run", "deb", "rpm"
    );

    private static final Set<String> RICH_MEDIA_ANNOTATIONS = Set.of("RichMedia", "Screen", "Movie", "Sound", "3D");
    private static final Set<String> SAFE_URI_SCHEMES = Set.of("http", "https", "mailto", "tel");

    /**
     * A web address written without a scheme, such as {@code www.example.com/page}. Textbooks and slides
     * contain many of these, and viewers open them as web links.
     */
    private static final Pattern WEB_ADDRESS = Pattern.compile(
        "www\\.[a-z0-9-]+(?:\\.[a-z0-9-]+)+(?::\\d{1,5})?(?:[/?#]\\S*)?", Pattern.CASE_INSENSITIVE);

    private static final COSName ANNOT_FILE_ATTACHMENT = COSName.getPDFName("FileAttachment");
    private static final COSName XFA = COSName.getPDFName("XFA");
    private static final COSName NEEDS_RENDERING = COSName.getPDFName("NeedsRendering");
    private static final COSName COLLECTION = COSName.getPDFName("Collection");
    private static final COSName JBIG2 = COSName.getPDFName("JBIG2Decode");

    /**
     * Analyzes {@code input} and writes the sanitized copy to {@code output}.
     *
     * @throws APIException when the file is not a usable PDF
     */
    public Result sanitize(Path input, Path output, int maxPages) {
        Findings findings = new Findings();
        RawLayout raw = inspectRawLayout(input);

        if (raw.headerOffset() < 0) {
            throw new APIException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, ErrorCode.NOT_A_PDF);
        }

        if (raw.headerOffset() > 0) {
            findings.add(ThreatCode.PREPENDED_DATA, raw.headerOffset() + " bytes");
        }

        if (raw.trailingBytes() > 0) {
            findings.add(ThreatCode.APPENDED_DATA, raw.trailingBytes() + " bytes");
        }

        int revisions = raw.linearized() ? raw.eofMarkers() - 1 : raw.eofMarkers();

        if (revisions > 1) {
            findings.add(ThreatCode.INCREMENTAL_UPDATES, revisions - 1 + " updates");
        }

        try (PDDocument document = load(input)) {
            int pages = document.getNumberOfPages();

            if (pages == 0) {
                throw new APIException(HttpStatus.UNPROCESSABLE_CONTENT, ErrorCode.CORRUPTED_PDF);
            }

            if (pages > maxPages) {
                throw new APIException(HttpStatus.UNPROCESSABLE_CONTENT, ErrorCode.TOO_MANY_PAGES, maxPages);
            }

            boolean encrypted = document.isEncrypted();

            if (encrypted) {
                document.setAllSecurityToBeRemoved(true);
                findings.add(ThreatCode.ENCRYPTION_REMOVED, null);
            }

            PDFMetadata metadata = readMetadata(document, encrypted);

            stripPageAnnotations(document, findings);
            inspectForm(document, findings);
            new GraphWalker(findings).walk(document.getDocument().getTrailer());
            stripCatalog(document.getDocumentCatalog().getCOSObject(), findings);

            document.save(output.toFile(), CompressParameters.DEFAULT_COMPRESSION);
            return new Result(findings.toList(), metadata);
        } catch (InvalidPasswordException exception) {
            throw new APIException(HttpStatus.UNPROCESSABLE_CONTENT, ErrorCode.PASSWORD_PROTECTED);
        } catch (IOException | IllegalArgumentException | IllegalStateException | ClassCastException exception) {
            throw new APIException(HttpStatus.UNPROCESSABLE_CONTENT, ErrorCode.CORRUPTED_PDF);
        }
    }

    /**
     * Opens a PDF with a temp-file only stream cache so huge content streams
     * never land on the heap.
     */
    public static PDDocument load(Path input) throws IOException {
        return Loader.loadPDF(new RandomAccessReadBufferedFile(input.toFile()), "", null, null,
            IOUtils.createTempFileOnlyStreamCache());
    }

    // ---------------------------------------------------------------------
    // Raw byte layout
    // ---------------------------------------------------------------------

    private RawLayout inspectRawLayout(Path input) {
        byte[] header = "%PDF-".getBytes();
        byte[] eof = "%%EOF".getBytes();
        byte[] linearized = "/Linearized".getBytes();

        long headerOffset = -1;
        long lastEofEnd = -1;
        int eofCount = 0;
        boolean isLinearized = false;

        int headerMatch = 0;
        int eofMatch = 0;
        int linearizedMatch = 0;
        long position = 0;

        try (InputStream stream = new BufferedInputStream(Files.newInputStream(input), 64 * 1024)) {
            int value;

            while ((value = stream.read()) != -1) {
                byte current = (byte) value;

                if (headerOffset < 0 && position < 1024) {
                    headerMatch = current == header[headerMatch] ? headerMatch + 1 : (current == header[0] ? 1 : 0);

                    if (headerMatch == header.length) {
                        headerOffset = position - header.length + 1;
                    }
                }

                if (!isLinearized && position < 2048) {
                    linearizedMatch = current == linearized[linearizedMatch]
                        ? linearizedMatch + 1 : (current == linearized[0] ? 1 : 0);

                    if (linearizedMatch == linearized.length) {
                        isLinearized = true;
                    }
                }

                eofMatch = current == eof[eofMatch] ? eofMatch + 1 : (current == eof[0] ? 1 : 0);

                if (eofMatch == eof.length) {
                    eofCount++;
                    lastEofEnd = position + 1;
                    eofMatch = 0;
                }

                position++;
            }
        } catch (IOException exception) {
            throw new APIException(HttpStatus.UNPROCESSABLE_CONTENT, ErrorCode.CORRUPTED_PDF);
        }

        long trailing = lastEofEnd < 0 ? 0 : significantTrailingBytes(input, lastEofEnd, position);
        return new RawLayout(headerOffset, eofCount, isLinearized, trailing);
    }

    /**
     * Counts bytes after the last {@code %%EOF} that are not whitespace or NUL
     * padding. Some generators pad files, which is harmless.
     */
    private long significantTrailingBytes(Path input, long from, long size) {
        if (size - from <= 0) {
            return 0;
        }

        try (RandomAccessFile file = new RandomAccessFile(input.toFile(), "r")) {
            file.seek(from);
            long significant = 0;
            byte[] buffer = new byte[8192];
            int read;

            while ((read = file.read(buffer)) != -1) {
                for (int i = 0; i < read; i++) {
                    byte current = buffer[i];

                    if (current != 0 && current != ' ' && current != '\r' && current != '\n' && current != '\t'
                        && current != '\f') {
                        significant++;
                    }
                }
            }

            return significant > 16 ? significant : 0;
        } catch (IOException exception) {
            return 0;
        }
    }

    // ---------------------------------------------------------------------
    // Structural passes
    // ---------------------------------------------------------------------

    private void stripPageAnnotations(PDDocument document, Findings findings) {
        for (PDPage page : document.getPages()) {
            COSArray annotations = page.getCOSObject().getCOSArray(COSName.ANNOTS);

            if (annotations == null) {
                continue;
            }

            for (int index = annotations.size() - 1; index >= 0; index--) {
                if (!(annotations.getObject(index) instanceof COSDictionary annotation)) {
                    continue;
                }

                COSName subtype = annotation.getCOSName(COSName.SUBTYPE);

                if (subtype == null) {
                    continue;
                }

                if (ANNOT_FILE_ATTACHMENT.equals(subtype)) {
                    String name = fileSpecName(annotation.getDictionaryObject(COSName.FS));
                    findings.add(isExecutable(name) ? ThreatCode.EMBEDDED_EXECUTABLE : ThreatCode.EMBEDDED_FILE, name);
                    annotations.remove(index);
                } else if (RICH_MEDIA_ANNOTATIONS.contains(subtype.getName())) {
                    findings.add(ThreatCode.RICH_MEDIA, subtype.getName());
                    annotations.remove(index);
                }
            }
        }
    }

    private void inspectForm(PDDocument document, Findings findings) {
        PDDocumentCatalog catalog = document.getDocumentCatalog();
        PDAcroForm form = catalog.getAcroForm(null);

        if (form == null) {
            return;
        }

        COSDictionary dictionary = form.getCOSObject();

        if (dictionary.containsKey(XFA)) {
            findings.add(ThreatCode.XFA_FORM, null);
            dictionary.removeItem(XFA);
        }

        dictionary.removeItem(NEEDS_RENDERING);

        int fields = 0;

        for (PDField field : form.getFieldTree()) {
            fields++;

            if (field instanceof PDSignatureField signature && signature.getSignature() != null) {
                findings.add(ThreatCode.SIGNATURE_INVALIDATED, field.getFullyQualifiedName());
            }
        }

        if (fields > 0) {
            findings.addCount(ThreatCode.INTERACTIVE_FORM, fields);
        }
    }

    private void stripCatalog(COSDictionary catalog, Findings findings) {
        COSBase openAction = catalog.getDictionaryObject(COSName.OPEN_ACTION);

        if (openAction instanceof COSDictionary action) {
            COSName type = action.getCOSName(COSName.S);

            if (type == null || !"GoTo".equals(type.getName())) {
                findings.add(ThreatCode.OPEN_ACTION, type == null ? null : type.getName());
                catalog.removeItem(COSName.OPEN_ACTION);
            }
        }

        if (catalog.getDictionaryObject(COSName.NAMES) instanceof COSDictionary names) {
            names.removeItem(COSName.JAVA_SCRIPT);
            names.removeItem(COSName.EMBEDDED_FILES);
        }

        if (catalog.containsKey(COLLECTION)) {
            findings.add(ThreatCode.PORTFOLIO, null);
            catalog.removeItem(COLLECTION);
        }
    }

    // ---------------------------------------------------------------------
    // Metadata
    // ---------------------------------------------------------------------

    private PDFMetadata readMetadata(PDDocument document, boolean encrypted) {
        PDDocumentInformation info = document.getDocumentInformation();
        PDDocumentCatalog catalog = document.getDocumentCatalog();

        Map<String, String> custom = new LinkedHashMap<>();
        Set<String> standard = Set.of("Title", "Author", "Subject", "Keywords", "Creator", "Producer",
            "CreationDate", "ModDate", "Trapped");

        for (String key : info.getMetadataKeys()) {
            if (!standard.contains(key) && custom.size() < 30) {
                String value = info.getCustomMetadataValue(key);

                if (value != null) {
                    custom.put(truncate(key), truncate(value));
                }
            }
        }

        PDRectangle box = document.getPage(0).getMediaBox();
        int xmpBytes = 0;
        String xmp = null;

        if (catalog.getMetadata() != null) {
            xmpBytes = (int) catalog.getMetadata().getCOSObject().getLength();

            try (InputStream stream = catalog.getMetadata().createInputStream()) {
                xmp = new String(stream.readNBytes(XMP_LIMIT), StandardCharsets.UTF_8).strip();
            } catch (IOException | RuntimeException exception) {
                xmp = null;
            }
        }

        PDAcroForm form = catalog.getAcroForm(null);
        int signatures;

        try {
            signatures = document.getSignatureDictionaries().size();
        } catch (RuntimeException exception) {
            signatures = 0;
        }

        return new PDFMetadata(
            truncate(info.getTitle()),
            truncate(info.getAuthor()),
            truncate(info.getSubject()),
            truncate(info.getKeywords()),
            truncate(info.getCreator()),
            truncate(info.getProducer()),
            toInstant(safeCalendar(info, true)),
            toInstant(safeCalendar(info, false)),
            truncate(catalog.getLanguage()),
            String.valueOf(document.getVersion()),
            document.getNumberOfPages(),
            round(box.getWidth() * 25.4 / 72.0),
            round(box.getHeight() * 25.4 / 72.0),
            encrypted,
            catalog.getMarkInfo() != null && catalog.getMarkInfo().isMarked(),
            catalog.getMetadata() != null,
            xmpBytes,
            xmp,
            form != null && !form.getFields().isEmpty(),
            signatures,
            custom
        );
    }

    private static Calendar safeCalendar(PDDocumentInformation info, boolean creation) {
        try {
            return creation ? info.getCreationDate() : info.getModificationDate();
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private static java.time.Instant toInstant(Calendar calendar) {
        return calendar == null ? null : calendar.toInstant();
    }

    private static double round(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private static String truncate(String value) {
        if (value == null) {
            return null;
        }

        String cleaned = value.replaceAll("\\p{Cntrl}", " ").strip();

        if (cleaned.isEmpty()) {
            return null;
        }

        return cleaned.length() > METADATA_VALUE_LIMIT ? cleaned.substring(0, METADATA_VALUE_LIMIT) + '…' : cleaned;
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    static String fileSpecName(COSBase spec) {
        if (spec instanceof COSObject object) {
            spec = object.getObject();
        }

        if (spec instanceof COSDictionary dictionary) {
            for (COSName key : List.of(COSName.UF, COSName.F, COSName.DOS, COSName.UNIX, COSName.MAC)) {
                String value = dictionary.getString(key);

                if (value != null && !value.isBlank()) {
                    return truncate(value);
                }
            }

            if (dictionary.getDictionaryObject(COSName.WIN) instanceof COSDictionary windows) {
                String value = windows.getString(COSName.F);

                if (value != null) {
                    return truncate(value);
                }
            }
        }

        if (spec instanceof org.apache.pdfbox.cos.COSString string) {
            return truncate(string.getString());
        }

        return "unnamed";
    }

    static boolean isExecutable(String name) {
        if (name == null) {
            return false;
        }

        int dot = name.lastIndexOf('.');
        return dot >= 0 && EXECUTABLE_EXTENSIONS.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT).strip());
    }

    /**
     * Depth first walk over the whole object graph reachable from the trailer.
     * Every dictionary is checked after its children so nested action chains
     * are recorded before their parent is neutralized.
     */
    private static final class GraphWalker {

        private final Findings findings;
        private final Set<COSBase> visited = Collections.newSetFromMap(new IdentityHashMap<>());

        private GraphWalker(Findings findings) {
            this.findings = findings;
        }

        void walk(COSDictionary trailer) {
            List<COSBase> stack = new ArrayList<>();

            for (Map.Entry<COSName, COSBase> entry : trailer.entrySet()) {
                if (!COSName.ENCRYPT.equals(entry.getKey())) {
                    stack.add(entry.getValue());
                }
            }

            // Iterative post-order traversal, avoids stack overflows on deep trees.
            List<COSDictionary> order = new ArrayList<>();

            while (!stack.isEmpty()) {
                COSBase base = stack.removeLast();

                if (base instanceof COSObject reference) {
                    base = reference.getObject();
                }

                if (base == null || !visited.add(base)) {
                    continue;
                }

                if (base instanceof COSDictionary dictionary) {
                    order.add(dictionary);

                    for (COSBase child : dictionary.getValues()) {
                        stack.add(child);
                    }
                } else if (base instanceof COSArray array) {
                    for (int index = 0; index < array.size(); index++) {
                        stack.add(array.get(index));
                    }
                }
            }

            for (int index = order.size() - 1; index >= 0; index--) {
                inspect(order.get(index));
            }
        }

        private void inspect(COSDictionary dictionary) {
            if (dictionary instanceof COSStream stream) {
                inspectStream(stream);
                return;
            }

            if (dictionary.getDictionaryObject(COSName.AA) instanceof COSDictionary additional) {
                findings.addCount(ThreatCode.ADDITIONAL_ACTIONS, Math.max(1, additional.size()));
                dictionary.removeItem(COSName.AA);
            }

            COSName action = dictionary.getCOSName(COSName.S);

            if (action != null && inspectAction(dictionary, action.getName())) {
                return;
            }

            if (dictionary.containsKey(COSName.JS)) {
                findings.add(ThreatCode.JAVASCRIPT, null);
                dictionary.removeItem(COSName.JS);
            }

            if (dictionary.containsKey(COSName.EF)) {
                String name = fileSpecName(dictionary);
                findings.add(isExecutable(name) ? ThreatCode.EMBEDDED_EXECUTABLE : ThreatCode.EMBEDDED_FILE, name);
                dictionary.removeItem(COSName.EF);
                dictionary.removeItem(COSName.getPDFName("RF"));
            }
        }

        /**
         * @return true when the dictionary was an action and has been handled
         */
        private boolean inspectAction(COSDictionary dictionary, String type) {
            switch (type) {
                case "JavaScript" -> neutralize(dictionary, ThreatCode.JAVASCRIPT, null);
                case "Launch" -> neutralize(dictionary, ThreatCode.LAUNCH_ACTION,
                    fileSpecName(dictionary.getDictionaryObject(COSName.F)));
                case "SubmitForm" -> neutralize(dictionary, ThreatCode.SUBMIT_FORM,
                    fileSpecName(dictionary.getDictionaryObject(COSName.F)));
                case "ImportData" -> neutralize(dictionary, ThreatCode.IMPORT_DATA,
                    fileSpecName(dictionary.getDictionaryObject(COSName.F)));
                case "GoToR", "GoToE" -> neutralize(dictionary, ThreatCode.REMOTE_GOTO,
                    fileSpecName(dictionary.getDictionaryObject(COSName.F)));
                case "RichMediaExecute", "Rendition", "Movie", "Sound", "GoTo3DView" ->
                    neutralize(dictionary, ThreatCode.RICH_MEDIA, type);
                case "URI" -> inspectUri(dictionary);
                default -> {
                    return false;
                }
            }

            return true;
        }

        private void inspectUri(COSDictionary dictionary) {
            String uri = dictionary.getString(COSName.URI);

            if (uri == null || uri.isBlank()) {
                return;
            }

            String trimmed = uri.strip();
            String scheme = scheme(trimmed);

            if (scheme == null && WEB_ADDRESS.matcher(trimmed).matches()) {
                trimmed = "https://" + trimmed;
                scheme = "https";
                dictionary.setString(COSName.URI, trimmed);
            }

            if (scheme == null || !SAFE_URI_SCHEMES.contains(scheme)) {
                neutralize(dictionary, ThreatCode.DANGEROUS_URI, truncate(trimmed));
                return;
            }

            findings.add(ThreatCode.EXTERNAL_LINKS, host(trimmed, scheme));
        }

        private void inspectStream(COSStream stream) {
            COSBase filter = stream.getDictionaryObject(COSName.FILTER);

            if (JBIG2.equals(filter) || filter instanceof COSArray array && array.toList().contains(JBIG2)) {
                findings.add(ThreatCode.JBIG2_IMAGES, null);
            }
        }

        private void neutralize(COSDictionary dictionary, ThreatCode code, String sample) {
            findings.add(code, sample);
            dictionary.clear();
        }

        private static String scheme(String uri) {
            int colon = uri.indexOf(':');

            if (colon <= 0) {
                return uri.startsWith("\\\\") || uri.startsWith("//") ? "unc" : null;
            }

            return uri.substring(0, colon).toLowerCase(Locale.ROOT);
        }

        private static String host(String uri, String scheme) {
            if (!scheme.startsWith("http")) {
                return scheme + ':';
            }

            try {
                String host = URI.create(uri.replace(" ", "%20")).getHost();
                return host == null ? scheme + ':' : host.toLowerCase(Locale.ROOT);
            } catch (IllegalArgumentException exception) {
                return scheme + ':';
            }
        }
    }

    /**
     * Accumulates findings per code, keeping a bounded list of samples.
     */
    private static final class Findings {

        private final Map<ThreatCode, Integer> counts = new EnumMap<>(ThreatCode.class);
        private final Map<ThreatCode, Set<String>> samples = new EnumMap<>(ThreatCode.class);

        void add(ThreatCode code, String sample) {
            addCount(code, 1);

            if (sample != null) {
                Set<String> set = samples.computeIfAbsent(code, _ -> new LinkedHashSet<>());

                if (set.size() < SAMPLE_LIMIT) {
                    set.add(sample);
                }
            }
        }

        void addCount(ThreatCode code, int count) {
            counts.merge(code, count, Integer::sum);
        }

        List<ThreatReport.Finding> toList() {
            List<ThreatReport.Finding> result = new ArrayList<>();

            for (Iterator<Map.Entry<ThreatCode, Integer>> it = counts.entrySet().iterator(); it.hasNext(); ) {
                Map.Entry<ThreatCode, Integer> entry = it.next();
                ThreatCode code = entry.getKey();
                result.add(new ThreatReport.Finding(code, code.getSeverity(), entry.getValue(), code.isRemoved(),
                    List.copyOf(samples.getOrDefault(code, Set.of()))));
            }

            result.sort(Comparator.comparing((ThreatReport.Finding finding) -> finding.severity().ordinal())
                .reversed().thenComparing(finding -> finding.code().ordinal()));
            return result;
        }
    }

    private record RawLayout(long headerOffset, int eofMarkers, boolean linearized, long trailingBytes) {
    }

    /**
     * @param findings everything that was detected, most severe first
     * @param metadata descriptive data of the original file
     */
    public record Result(List<ThreatReport.Finding> findings, PDFMetadata metadata) {

        public ThreatReport toReport(String scanEngine) {
            Severity worst = Severity.INFO;
            int score = 0;
            int removed = 0;

            for (ThreatReport.Finding finding : findings) {
                Severity severity = finding.severity();

                if (severity.ordinal() > worst.ordinal()) {
                    worst = severity;
                }

                int extra = Math.min(finding.count(), 5) - 1;
                score += severity.getWeight() + extra * severity.getWeight() / 4;

                if (finding.removed()) {
                    removed += finding.count();
                }
            }

            score = Math.min(100, score);
            return new ThreatReport(RiskLevel.fromScore(score, worst), score, removed, findings, scanEngine);
        }
    }
}
