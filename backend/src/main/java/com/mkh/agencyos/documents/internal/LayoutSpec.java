package com.mkh.agencyos.documents.internal;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/** Typed view over a layout spec JSON (docs/06). Coordinates: top-left origin, text baseline. */
public final class LayoutSpec {

    public record Slot(String font, double size, String color, double x, double y, String align,
                       Double maxWidth, Double minSize, boolean uppercase, String followsSlot) { }

    public record Box(double x0, double x1, double firstTop, double height, double step, int maxBoxes, String fill,
                      String labelFont, double labelSize, String labelColor, double labelX, double labelBaselineOffset,
                      String valueFont, double valueSize, String valueColor, double valueRightX, double valueBaselineOffset, double valueMinSize) { }

    public record Lines(String font, double size, double minSize, String color, double x, double maxWidth, boolean uppercase, List<Double> baselines) { }

    private final Map<String, Object> root;

    private LayoutSpec(Map<String, Object> root) { this.root = root; }

    @SuppressWarnings("unchecked")
    public static LayoutSpec read(InputStream in) throws IOException {
        return new LayoutSpec((Map<String, Object>) MiniJson.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
    }

    public double pageHeight() { return num(map("page"), "height"); }
    public String underStationery() { return (String) map("stationery").get("under"); }
    public String overStationery() { return (String) map("stationery").get("over"); }

    @SuppressWarnings("unchecked")
    public Map<String, String> fonts() { return (Map<String, String>) (Map<?, ?>) map("fonts"); }

    public String constant(String key) {
        Object v = map("constants").get(key);
        if (v == null) throw new IllegalArgumentException("Missing constant " + key);
        return (String) v;
    }

    public Slot slot(String key) {
        Map<String, Object> m = sub(map("slots"), key);
        double size = num(m, "size");
        return new Slot((String) m.get("font"), size, (String) m.get("color"), num(m, "x"), num(m, "y"),
                (String) m.getOrDefault("align", "left"), optNum(m, "maxWidth"),
                m.containsKey("minSize") ? num(m, "minSize") : size * 0.7,
                Boolean.TRUE.equals(m.get("uppercase")), (String) m.get("followsSlot"));
    }

    public boolean hasSlot(String key) { return map("slots").containsKey(key); }

    @SuppressWarnings("unchecked")
    public Lines lines() {
        Map<String, Object> m = map("lineItems");
        return new Lines((String) m.get("font"), num(m, "size"), num(m, "minSize"), (String) m.get("color"), num(m, "x"),
                num(m, "maxWidth"), Boolean.TRUE.equals(m.get("uppercase")),
                ((List<Object>) m.get("baselines")).stream().map(o -> ((Number) o).doubleValue()).toList());
    }

    public Box totals() {
        Map<String, Object> t = map("totals");
        Map<String, Object> l = sub(t, "label");
        Map<String, Object> v = sub(t, "value");
        return new Box(num(t, "x0"), num(t, "x1"), num(t, "firstTop"), num(t, "height"), num(t, "step"), (int) num(t, "maxBoxes"),
                (String) t.get("fill"), (String) l.get("font"), num(l, "size"), (String) l.get("color"), num(l, "x"), num(l, "baselineOffset"),
                (String) v.get("font"), num(v, "size"), (String) v.get("color"), num(v, "rightX"), num(v, "baselineOffset"), num(v, "minSize"));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> map(String key) {
        Object v = root.get(key);
        if (!(v instanceof Map)) throw new IllegalArgumentException("Layout spec missing section " + key);
        return (Map<String, Object>) v;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> sub(Map<String, Object> m, String key) {
        Object v = m.get(key);
        if (!(v instanceof Map)) throw new IllegalArgumentException("Layout spec missing " + key);
        return (Map<String, Object>) v;
    }

    private static double num(Map<String, Object> m, String key) {
        Object v = m.get(key);
        if (!(v instanceof Number n)) throw new IllegalArgumentException("Layout spec missing number " + key);
        return n.doubleValue();
    }

    private static Double optNum(Map<String, Object> m, String key) {
        return m.get(key) instanceof Number n ? n.doubleValue() : null;
    }
}
