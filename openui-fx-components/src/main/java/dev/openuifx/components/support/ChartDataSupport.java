package dev.openuifx.components.support;

import dev.openuifx.api.Props;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Normalizes OpenUI chart props across standard, tabular (Query), and legacy Slice/Point formats.
 */
public final class ChartDataSupport {

    /** react-ui's tooltip text for a value a series does not have ({@code MISSING_VALUE_LABEL}). */
    public static final String MISSING_VALUE_LABEL = "No data";

    public record SeriesData(String category, List<Double> values) {}
    public record SliceData(String category, double value) {}
    public record ScatterPoint(double x, double y, Double z) {}
    public record ScatterSeriesData(String name, List<ScatterPoint> points) {}
    public record Chart2D(List<String> labels, List<SeriesData> series) {
        /**
         * A label that repeats an earlier one gets zero-width spaces after it, so each row keeps
         * its own band, as in react-ui: a category axis takes each category once.
         */
        public Chart2D {
            if (labels != null) labels = distinctLabels(labels);
        }

        /** A forward reference can supply a series name several pulses before its values. */
        public boolean hasSamples() {
            for (SeriesData row : series) {
                int count = Math.min(labels.size(), row.values().size());
                for (int i = 0; i < count; i++) {
                    if (row.values().get(i) != null) return true;
                }
            }
            return false;
        }
    }

    private ChartDataSupport() {}

    /** The character {@link Chart2D} appends to a repeated label. */
    private static final char REPEAT_MARK = '\u200B';

    private static List<String> distinctLabels(List<String> labels) {
        Set<String> seen = new HashSet<>();
        List<String> out = null;
        for (int i = 0; i < labels.size(); i++) {
            String label = labels.get(i), unique = label;
            while (!seen.add(unique)) unique += REPEAT_MARK;
            if (out == null && !unique.equals(label)) out = new ArrayList<>(labels.subList(0, i));
            if (out != null) out.add(unique);
        }
        return out == null ? labels : List.copyOf(out);
    }

    /** A label as written, without the marks that keep a repeated one distinct on the axis. */
    public static String label(String label) {
        int end = label.length();
        while (end > 0 && label.charAt(end - 1) == REPEAT_MARK) end--;
        return label.substring(0, end);
    }

    /**
     * Parses 2D chart data from (labels, series) supporting both:
     * 1) labels: String[], series: Series(category, values)[]
     * 2) Tabular format from Query: labels: colNames[], series: Object[][] rows
     */
    public static Chart2D extract2D(Props props) {
        List<String> rawLabels = ComponentSupport.stringList(props, "labels");
        List<Object> rawSeries = props.list("series");
        if (rawSeries == null || rawSeries.isEmpty()) {
            Object r = props.raw("series");
            if (r instanceof List<?> l) rawSeries = new ArrayList<>(l);
            else rawSeries = List.of();
        }

        // Tabular format: series is a 2D array of rows
        if (!rawSeries.isEmpty() && rawSeries.get(0) instanceof List<?> firstRow && rawLabels.size() >= 2) {
            List<String> categories = new ArrayList<>(rawSeries.size());
            int seriesCount = rawLabels.size() - 1;
            List<List<Double>> buckets = new ArrayList<>(seriesCount);
            for (int s = 0; s < seriesCount; s++) buckets.add(new ArrayList<>());

            for (Object rowObj : rawSeries) {
                if (!(rowObj instanceof List<?> row) || row.isEmpty()) continue;
                categories.add(row.get(0) == null ? "" : ComponentSupport.jsText(row.get(0)));
                for (int s = 0; s < seriesCount; s++) {
                    Object cell = (s + 1) < row.size() ? row.get(s + 1) : null;
                    buckets.get(s).add(ComponentSupport.toDouble(cell));
                }
            }

            List<SeriesData> series = new ArrayList<>(seriesCount);
            for (int s = 0; s < seriesCount; s++) {
                series.add(new SeriesData(rawLabels.get(s + 1), buckets.get(s)));
            }
            return new Chart2D(categories, series);
        }

        // Standard format: Series UINodes or Maps
        List<SeriesData> series = new ArrayList<>();
        List<UINode> seriesNodes = ComponentSupport.uiChildren(props, "series");
        if (!seriesNodes.isEmpty()) {
            for (UINode sNode : seriesNodes) {
                String cat = ComponentSupport.str(sNode.props(), "category", "Series");
                series.add(new SeriesData(cat, doubles(sNode.props().list("values"))));
            }
        } else {
            for (Object item : rawSeries) {
                if (item instanceof Map<?, ?> m) {
                    Map<String, Object> map = ComponentSupport.asMap(m);
                    String cat = ComponentSupport.mapStr(map, "category", "Series");
                    series.add(new SeriesData(cat, doubles(ComponentSupport.asList(map.get("values")))));
                }
            }
        }

        return new Chart2D(rawLabels, series);
    }

    /** Each value as a number, or null where it is not one, so the values keep their positions. */
    private static List<Double> doubles(List<Object> raw) {
        List<Double> values = new ArrayList<>(raw.size());
        for (Object v : raw) values.add(ComponentSupport.toDouble(v));
        return values;
    }

    /**
     * Parses 1D chart data supporting both (labels[], values[]) and legacy Slice[] in labels.
     */
    public static List<SliceData> extract1D(Props props) {
        List<String> labels = ComponentSupport.stringList(props, "labels");
        List<Object> valuesRaw = props.list("values");

        if (!labels.isEmpty() && valuesRaw != null && !valuesRaw.isEmpty()) {
            List<SliceData> out = new ArrayList<>(labels.size());
            for (int i = 0; i < labels.size(); i++) {
                Double d = i < valuesRaw.size() ? ComponentSupport.toDouble(valuesRaw.get(i)) : 0.0;
                out.add(new SliceData(labels.get(i), d != null ? Math.max(0, d) : 0.0));
            }
            return out;
        }

        // Legacy fallback: Slice UINodes passed as first argument ("labels")
        List<UINode> sliceNodes = ComponentSupport.uiChildren(props, "labels");
        if (!sliceNodes.isEmpty()) {
            List<SliceData> out = new ArrayList<>(sliceNodes.size());
            for (UINode s : sliceNodes) {
                String cat = ComponentSupport.str(s.props(), "category", "");
                double val = ComponentSupport.num(s.props(), "value", 0);
                out.add(new SliceData(cat, Math.max(0, val)));
            }
            return out;
        }

        return List.of();
    }

    /**
     * Parses ScatterChart datasets of ScatterSeries(name, points: Point(x, y, z)[]).
     */
    public static List<ScatterSeriesData> extractScatter(Props props) {
        List<ScatterSeriesData> out = new ArrayList<>();
        List<UINode> datasets = ComponentSupport.uiChildren(props, "datasets");
        if (!datasets.isEmpty()) {
            for (UINode ds : datasets) {
                String name = ComponentSupport.str(ds.props(), "name", "Series");
                List<ScatterPoint> pts = new ArrayList<>();
                List<UINode> ptNodes = ComponentSupport.uiChildren(ds.props(), "points");
                if (!ptNodes.isEmpty()) {
                    for (UINode pt : ptNodes) {
                        Double x = ComponentSupport.numOrNull(pt.props(), "x");
                        Double y = ComponentSupport.numOrNull(pt.props(), "y");
                        if (x != null && y != null) {
                            pts.add(new ScatterPoint(x, y, ComponentSupport.numOrNull(pt.props(), "z")));
                        }
                    }
                } else {
                    addPoints(pts, ds.props().list("points"));
                }
                out.add(new ScatterSeriesData(name, pts));
            }
            return out;
        }

        // Fallback if datasets are raw maps
        for (Object rawDs : props.list("datasets")) {
            Map<String, Object> dsMap = ComponentSupport.asMap(rawDs);
            if (dsMap.isEmpty()) continue;
            String name = ComponentSupport.mapStr(dsMap, "name", "Series");
            List<ScatterPoint> pts = new ArrayList<>();
            addPoints(pts, ComponentSupport.asList(dsMap.get("points")));
            out.add(new ScatterSeriesData(name, pts));
        }
        return out;
    }

    /** Adds the points given as maps of x, y and an optional z, skipping any without both x and y. */
    private static void addPoints(List<ScatterPoint> pts, List<Object> rawPoints) {
        for (Object rawPt : rawPoints) {
            Map<String, Object> m = ComponentSupport.asMap(rawPt);
            Double x = ComponentSupport.toDouble(m.get("x"));
            Double y = ComponentSupport.toDouble(m.get("y"));
            if (x != null && y != null) {
                pts.add(new ScatterPoint(x, y, ComponentSupport.toDouble(m.get("z"))));
            }
        }
    }

    /** Builds a clean horizontal legend bar using square plotter swatches. */
    public static FlowPane buildLegend(List<String> names, RenderContext ctx) {
        FlowPane legend = new FlowPane(14, 6);
        legend.getStyleClass().add("openui-chart-legend");
        legend.setAlignment(Pos.CENTER);
        updateLegend(legend, names, ctx);
        return legend;
    }

    public static void updateLegend(FlowPane legend, List<String> names, RenderContext ctx) {
        updateLegend(legend, names, ctx, false);
    }

    private record LegendKey(List<String> names, boolean hollow, List<String> palette, boolean dark) {}

    public static void updateLegend(FlowPane legend, List<String> names, RenderContext ctx, boolean hollow) {
        var key = new LegendKey(List.copyOf(names), hollow, List.copyOf(ComponentSupport.palette(ctx)), ComponentSupport.isDark(ctx));
        if (key.equals(legend.getProperties().get(LegendKey.class))) return;
        legend.getProperties().put(LegendKey.class, key);

        List<Node> items = new ArrayList<>(names.size());
        Color surface = ComponentSupport.themeSurface(ctx);
        for (int i = 0; i < names.size(); i++) {
            Color c = ComponentSupport.paletteColor(ctx, i);
            Rectangle swatch = new Rectangle(7, 7);
            swatch.setArcWidth(0);
            swatch.setArcHeight(0);
            AccessibilitySupport.markDecorative(swatch);
            if (hollow) {
                swatch.setFill(surface);
                swatch.setStroke(c);
                swatch.setStrokeWidth(1.5);
            } else {
                swatch.setFill(c);
                swatch.setStroke(Color.TRANSPARENT);
            }
            Label lbl = new Label(names.get(i));
            lbl.getStyleClass().add("openui-chart-legend-label");
            HBox item = new HBox(6, swatch, lbl);
            item.setAlignment(Pos.CENTER_LEFT);
            items.add(item);
        }
        legend.getChildren().setAll(items);
        boolean hasItems = !items.isEmpty();
        if (legend.isVisible() != hasItems) legend.setVisible(hasItems);
        if (legend.isManaged() != hasItems) legend.setManaged(hasItems);
    }

    /**
     * Builds the empty plot box a chart shows while it has no samples. It keeps the plot's place and says
     * nothing: the model did not write a message, and the reference renderer shows none.
     */
    public static StackPane buildEmptyPlaceholder(double height) {
        StackPane box = new StackPane();
        box.getStyleClass().add("openui-chart-empty");
        box.setFocusTraversable(false);
        box.setMinHeight(48);
        box.setPrefHeight(height);
        box.setMaxWidth(Double.MAX_VALUE);
        box.setVisible(false);
        box.setManaged(false);
        return box;
    }

    public static void setEmptyState(StackPane placeholder, Node chartBody, boolean empty, RenderContext ctx) {
        if (placeholder.isVisible() != empty) placeholder.setVisible(empty);
        if (placeholder.isManaged() != empty) placeholder.setManaged(empty);
        if (chartBody != null) {
            boolean showBody = !empty;
            if (chartBody.isVisible() != showBody) chartBody.setVisible(showBody);
            if (chartBody.isManaged() != showBody) chartBody.setManaged(showBody);
        }
    }

    /** Pick the stronger of the two brand inks in linear sRGB. */
    public static Color contrastInkFor(Color bg) {
        Color dark = Color.web("#141413");
        Color light = Color.web("#FBF9F4");
        double luminance = luminance(bg) + 0.05;
        return luminance / (luminance(dark) + 0.05) >= (luminance(light) + 0.05) / luminance
                ? dark : light;
    }

    private static double luminance(Color c) {
        return 0.2126 * linear(c.getRed()) + 0.7152 * linear(c.getGreen()) + 0.0722 * linear(c.getBlue());
    }

    private static double linear(double channel) {
        return channel <= 0.04045 ? channel / 12.92 : Math.pow((channel + 0.055) / 1.055, 2.4);
    }

    /** Builds CSS inline style overrides for javafx.scene.chart series and area fill colors from Theme.palette(). */
    public static void applySeriesColorsToChart(javafx.scene.chart.Chart chart, RenderContext ctx) {
        List<String> pal = ComponentSupport.palette(ctx);
        double fillAlpha = ComponentSupport.isDark(ctx) ? 0.18 : 0.12;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            String hex = pal.get(i % pal.size());
            Color c = ComponentSupport.parseColor(hex, Color.web("#1A1A18"));
            int r = (int) Math.round(c.getRed() * 255);
            int g = (int) Math.round(c.getGreen() * 255);
            int b = (int) Math.round(c.getBlue() * 255);
            sb.append("CHART_COLOR_").append(i + 1).append(": ").append(hex).append("; ");
            sb.append("CHART_COLOR_").append(i + 1).append("_TRANS_20: rgba(")
                    .append(r).append(',').append(g).append(',').append(b).append(',')
                    .append(String.format(Locale.ROOT, "%.2f", fillAlpha)).append("); ");
        }
        chart.setStyle(sb.toString());
    }

    // ── Screen-reader chart descriptions ─────────────────────────────────────

    /** Builds a concise, data-driven screen-reader summary for 2D charts. */
    public static String describe2D(String chartType, Chart2D data, String xLabel, String yLabel, boolean streaming) {
        StringBuilder sb = new StringBuilder(chartType);
        appendAxes(sb, yLabel, " by ", xLabel);
        if (data == null || !data.hasSamples()) {
            return streaming ? sb.toString() : sb.append(", no data").toString();
        }
        int seriesCount = data.series().size();
        sb.append(", ").append(seriesCount).append(" series: ");
        int maxSeries = Math.min(seriesCount, 4);
        for (int si = 0; si < maxSeries; si++) {
            if (si > 0) sb.append("; ");
            SeriesData s = data.series().get(si);
            String name = AccessibilitySupport.firstNonBlank(s.category(), "Series " + (si + 1));
            sb.append(name).append(" (");
            int count = Math.min(data.labels().size(), s.values().size());
            int shown = 0;
            for (int i = 0; i < count && shown < 5; i++) {
                Double v = s.values().get(i);
                if (v == null) continue;
                if (shown > 0) sb.append(", ");
                sb.append(label(data.labels().get(i))).append(' ').append(ComponentSupport.formatNumber(v));
                shown++;
            }
            if (count > 5) sb.append(", ...");
            sb.append(')');
        }
        if (seriesCount > maxSeries) {
            sb.append("; +").append(seriesCount - maxSeries).append(" more");
        }
        return sb.toString();
    }

    /** Appends " (y by x)", " (y)" or " (x)" for the axis titles that are set. */
    private static void appendAxes(StringBuilder sb, String yLabel, String joiner, String xLabel) {
        boolean hasY = yLabel != null && !yLabel.isBlank();
        boolean hasX = xLabel != null && !xLabel.isBlank();
        if (hasY && hasX) sb.append(" (").append(yLabel.trim()).append(joiner).append(xLabel.trim()).append(')');
        else if (hasY) sb.append(" (").append(yLabel.trim()).append(')');
        else if (hasX) sb.append(" (").append(xLabel.trim()).append(')');
    }

    /** Builds a concise, data-driven screen-reader summary for 1D charts (pie, donut, radial, stacked bar). */
    public static String describe1D(String chartType, List<SliceData> slices, boolean showPercent, boolean streaming) {
        if (slices == null || slices.isEmpty()) {
            return streaming ? chartType : chartType + ", no data";
        }
        double total = slices.stream().mapToDouble(SliceData::value).sum();
        if (showPercent && total <= 0) {
            return streaming ? chartType : chartType + ", no data";
        }
        StringBuilder sb = new StringBuilder(chartType);
        sb.append(", ").append(slices.size()).append(slices.size() == 1 ? " item: " : " items: ");
        int maxItems = Math.min(slices.size(), 6);
        for (int i = 0; i < maxItems; i++) {
            if (i > 0) sb.append(", ");
            SliceData s = slices.get(i);
            String cat = AccessibilitySupport.firstNonBlank(s.category(), "Item " + (i + 1));
            sb.append(cat).append(' ');
            if (showPercent && total > 0) {
                sb.append(String.format(Locale.ROOT, "%.0f%%", (s.value() / total) * 100.0));
            } else {
                sb.append(ComponentSupport.formatNumber(s.value()));
            }
        }
        if (slices.size() > maxItems) {
            sb.append(", ...");
        }
        return sb.toString();
    }

    /** Builds a concise, data-driven screen-reader summary for scatter charts. */
    public static String describeScatter(List<ScatterSeriesData> datasets, String xLabel, String yLabel, boolean streaming) {
        StringBuilder sb = new StringBuilder("Scatter chart");
        appendAxes(sb, yLabel, " vs ", xLabel);
        if (datasets == null || datasets.isEmpty() || datasets.stream().allMatch(ds -> ds.points().isEmpty())) {
            return streaming ? sb.toString() : sb.append(", no data").toString();
        }
        int seriesCount = datasets.size();
        sb.append(", ").append(seriesCount).append(" series: ");
        int maxSeries = Math.min(seriesCount, 4);
        for (int i = 0; i < maxSeries; i++) {
            if (i > 0) sb.append("; ");
            ScatterSeriesData ds = datasets.get(i);
            String name = AccessibilitySupport.firstNonBlank(ds.name(), "Series " + (i + 1));
            int pts = ds.points().size();
            sb.append(name).append(" (").append(pts).append(pts == 1 ? " point)" : " points)");
        }
        if (seriesCount > maxSeries) {
            sb.append("; +").append(seriesCount - maxSeries).append(" more");
        }
        return sb.toString();
    }
}
