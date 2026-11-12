package com.mkh.agencyos.documents.internal;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.Map;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.multipdf.LayerUtility;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.util.Matrix;

/**
 * Writes dynamic content onto the reference-derived stationery (docs/06):
 * under layer → text and boxes → watermark (over layer). One instance renders one document.
 */
public final class StationeryPdf implements AutoCloseable {

    private static final String BASE = "/documents/";

    private final LayoutSpec spec;
    private final PDDocument doc = new PDDocument();
    private final Map<String, PDType0Font> fonts = new HashMap<>();
    private final byte[] underBytes;
    private final PDFormXObject overForm;
    private final PDDocument overSource;
    private final float overOffsetX;
    private final float overOffsetY;
    private PDPageContentStream content;
    /** Top edge of the page in PDF units. The reference pages' media box does not start at y = 0. */
    private double pageTop;
    private double pageLeft;

    public StationeryPdf(LayoutSpec spec) {
        this.spec = spec;
        try {
            this.underBytes = resource(spec.underStationery());
            this.overSource = Loader.loadPDF(resource(spec.overStationery()));
            this.overForm = new LayerUtility(doc).importPageAsForm(overSource, 0);
            // importPageAsForm moves the page so its crop box starts at (0,0); the reference pages
            // start at y = 7.83, so the form is moved back when drawn (see finishPage).
            PDRectangle view = overSource.getPage(0).getCropBox();
            this.overOffsetX = view.getLowerLeftX();
            this.overOffsetY = view.getLowerLeftY();
            for (Map.Entry<String, String> f : spec.fonts().entrySet()) {
                try (InputStream in = stream(f.getValue())) {
                    fonts.put(f.getKey(), PDType0Font.load(doc, in, true));
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot load document stationery", e);
        }
    }

    public LayoutSpec spec() { return spec; }

    public void newPage() throws IOException {
        finishPage();
        PDDocument under = Loader.loadPDF(underBytes);
        PDPage page = doc.importPage(under.getPage(0));
        // importPage keeps a reference to the source document's objects; keep it open until save.
        openSources.add(under);
        pageTop = page.getMediaBox().getUpperRightY();
        pageLeft = page.getMediaBox().getLowerLeftX();
        content = new PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true);
    }

    private final java.util.List<PDDocument> openSources = new java.util.ArrayList<>();

    private void finishPage() throws IOException {
        if (content == null) return;
        content.saveGraphicsState();
        content.transform(Matrix.getTranslateInstance(overOffsetX, overOffsetY));
        content.drawForm(overForm);
        content.restoreGraphicsState();
        content.close();
        content = null;
    }

    public double width(String fontKey, String text, double size) throws IOException {
        return font(fontKey).getStringWidth(text) / 1000.0 * size;
    }

    /** Draws text; returns the x where the text ends. Shrinks to minSize, then cuts with "…", when maxWidth is set. */
    public double text(String fontKey, double size, String hexColor, double x, double y, String value, String align,
                       Double maxWidth, double minSize) throws IOException {
        String t = printable(fontKey, value == null ? "" : value);
        double s = size;
        if (maxWidth != null) {
            while (width(fontKey, t, s) > maxWidth && s - 0.25 >= minSize) s -= 0.25;
            if (width(fontKey, t, s) > maxWidth) {
                while (!t.isEmpty() && width(fontKey, t + "…", s) > maxWidth) t = t.substring(0, t.length() - 1);
                t = t.stripTrailing() + "…";
            }
        }
        double w = width(fontKey, t, s);
        double drawX = switch (align) {
            case "right" -> x - w;
            case "center" -> x - w / 2;
            default -> x;
        };
        float[] rgb = rgb(hexColor);
        content.beginText();
        content.setNonStrokingColor(rgb[0], rgb[1], rgb[2]);
        content.setFont(font(fontKey), (float) s);
        content.newLineAtOffset((float) (pageLeft + drawX), (float) (pageTop - y));
        content.showText(t);
        content.endText();
        return drawX + w;
    }

    public double slot(String key, String value, Double followX) throws IOException {
        LayoutSpec.Slot s = spec.slot(key);
        double x = (followX != null && s.followsSlot() != null) ? followX : s.x();
        String v = s.uppercase() ? value.toUpperCase(java.util.Locale.ROOT) : value;
        return text(s.font(), s.size(), s.color(), x, s.y(), v, s.align(), s.maxWidth(), s.minSize());
    }

    public void fillRect(double x0, double top, double x1, double bottom, String hexColor) throws IOException {
        float[] rgb = rgb(hexColor);
        content.setNonStrokingColor(rgb[0], rgb[1], rgb[2]);
        content.addRect((float) (pageLeft + x0), (float) (pageTop - bottom), (float) (x1 - x0), (float) (bottom - top));
        content.fill();
    }

    public byte[] toBytes() throws IOException {
        finishPage();
        doc.getDocumentInformation().setProducer("MKH Agency OS");
        doc.getDocumentInformation().setCreator("MKH Agency OS");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc.save(out);
        return out.toByteArray();
    }

    @Override
    public void close() throws IOException {
        if (content != null) content.close();
        for (PDDocument d : openSources) d.close();
        overSource.close();
        doc.close();
    }

    /** Replaces characters the embedded font cannot draw, instead of failing the whole document. */
    private String printable(String fontKey, String text) throws IOException {
        PDType0Font f = font(fontKey);
        StringBuilder sb = new StringBuilder(text.length());
        text.codePoints().forEach(cp -> {
            String ch = new String(Character.toChars(cp));
            try {
                f.encode(ch);
                sb.append(ch);
            } catch (IllegalArgumentException | IOException e) {
                sb.append(Character.isWhitespace(cp) ? " " : "?");
            }
        });
        return sb.toString();
    }

    private PDType0Font font(String key) {
        PDType0Font f = fonts.get(key);
        if (f == null) throw new IllegalArgumentException("Unknown font " + key);
        return f;
    }

    private static float[] rgb(String hex) {
        String h = hex.startsWith("#") ? hex.substring(1) : hex;
        return new float[] {Integer.parseInt(h.substring(0, 2), 16) / 255f, Integer.parseInt(h.substring(2, 4), 16) / 255f,
                Integer.parseInt(h.substring(4, 6), 16) / 255f};
    }

    private static byte[] resource(String path) throws IOException {
        try (InputStream in = stream(path)) { return in.readAllBytes(); }
    }

    private static InputStream stream(String path) throws IOException {
        InputStream in = StationeryPdf.class.getResourceAsStream(BASE + path);
        if (in == null) throw new IOException("Missing resource " + BASE + path);
        return in;
    }
}
