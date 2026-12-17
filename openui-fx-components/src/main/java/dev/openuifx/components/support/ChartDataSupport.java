package dev.openuifx.components.support;

import dev.openuifx.api.Props;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Normalizes OpenUI chart props across standard, tabular (Query), and legacy Slice/Point formats.
 */
public final class ChartDataSupport {

    public record SeriesData(String category, List<Double> values) {}
    public record SliceData(String category, double value) {}
    public record ScatterPoint(double x, double y, Double z) {}
    public record ScatterSeriesData(String name, List<ScatterPoint> points) {}
    public record Chart2D(List<String> labels, List<SeriesData> series) {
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
                categories.add(row.get(0) == null ? "" : String.valueOf(row.get(0)));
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
                List<Object> valsRaw = sNode.props().list("values");
                List<Double> vals = new ArrayList<>(valsRaw.size());
                for (Object v : valsRaw) {
                    vals.add(ComponentSupport.toDouble(v));
                }
                series.add(new SeriesData(cat, vals));
            }
        } else {
            for (Object item : rawSeries) {
                if (item instanceof Map<?, ?> m) {
                    Map<String, Object> map = ComponentSupport.asMap(m);
                    String cat = ComponentSupport.mapStr(map, "category", "Series");
                    List<Object> valsRaw = ComponentSupport.asList(map.get("values"));
                    List<Double> vals = new ArrayList<>(valsRaw.size());
                    for (Object v : valsRaw) {
                        vals.add(ComponentSupport.toDouble(v));
                    }
                    series.add(new SeriesData(cat, vals));
                }
            }
        }

        return new Chart2D(rawLabels, series);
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
                    for (Object rawPt : ds.props().list("points")) {
                        Map<String, Object> m = ComponentSupport.asMap(rawPt);
                        Double x = ComponentSupport.toDouble(m.get("x"));
                        Double y = ComponentSupport.toDouble(m.get("y"));
                        if (x != null && y != null) {
                            pts.add(new ScatterPoint(x, y, ComponentSupport.toDouble(m.get("z"))));
                        }
                    }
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
            for (Object rawPt : ComponentSupport.asList(dsMap.get("points"))) {
                Map<String, Object> m = ComponentSupport.asMap(rawPt);
                Double x = ComponentSupport.toDouble(m.get("x"));
                Double y = ComponentSupport.toDouble(m.get("y"));
                if (x != null && y != null) {
                    pts.add(new ScatterPoint(x, y, ComponentSupport.toDouble(m.get("z"))));
                }
            }
            out.add(new ScatterSeriesData(name, pts));
        }
        return out;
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

    /** Builds a technical figure caption ("FIG. 1 — ..."), auto-numbered structurally within the view. */
    public static Label buildCaption(Node chartContainer) {
        Label caption = new Label();
        caption.getStyleClass().add("openui-chart-caption");
        caption.setMaxWidth(Double.MAX_VALUE);
        caption.setWrapText(true);
        chartContainer.sceneProperty().addListener((obs, o, n) -> {
            if (n != null) {
                Object summary = caption.getProperties().get("openui.fig.summary");
                if (summary instanceof String s) {
                    applyCaptionText(caption, chartContainer, s);
                }
            }
        });
        return caption;
    }

    public static void updateCaption(Label caption, Node chartContainer, String summary) {
        String safe = summary == null ? "" : summary.trim();
        caption.getProperties().put("openui.fig.summary", safe);
        applyCaptionText(caption, chartContainer, safe);
    }

    private static void applyCaptionText(Label caption, Node chartContainer, String summary) {
        int figNum = resolveFigureNumber(chartContainer);
        String text = summary.isEmpty()
                ? "FIG. " + figNum
                : "FIG. " + figNum + " \u2014 " + summary.toUpperCase(Locale.ROOT);
        if (!text.equals(caption.getText())) {
            caption.setText(text);
        }
    }

    /** Computes deterministic 1-based figure index among all chart containers under the view root. */
    public static int resolveFigureNumber(Node target) {
        Parent root = null;
        Parent p = target.getParent();
        while (p != null) {
            root = p;
            if (p.getStyleClass().contains("openui-root")) break;
            p = p.getParent();
        }
        if (root == null) return 1;
        int[] counter = {0};
        int found = findChartIndex(root, target, counter);
        return found > 0 ? found : 1;
    }

    private static int findChartIndex(Node node, Node target, int[] counter) {
        if (node.getStyleClass().contains("openui-chart-container")) {
            counter[0]++;
            if (node == target) return counter[0];
        }
        if (node instanceof ViewportVBox vvb) {
            for (Node child : vvb.getLogicalChildren()) {
                int idx = findChartIndex(child, target, counter);
                if (idx > 0) return idx;
            }
        } else if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                int idx = findChartIndex(child, target, counter);
                if (idx > 0) return idx;
            }
        }
        return -1;
    }

    /** Builds a drafted empty/streaming placeholder box for charts awaiting data. */
    public static StackPane buildEmptyPlaceholder(double height) {
        Label lbl = new Label("[ AWAITING DATA ]");
        lbl.getStyleClass().add("openui-chart-empty-label");
        StackPane box = new StackPane(lbl);
        box.getStyleClass().add("openui-chart-empty");
        box.setFocusTraversable(false);
        box.setMinHeight(48);
        box.setPrefHeight(Math.min(80, height));
        lbl.setWrapText(true);
        box.setMaxWidth(Double.MAX_VALUE);
        box.getProperties().put("openui.empty.label", lbl);
        box.setVisible(false);
        box.setManaged(false);
        return box;
    }

    public static void setEmptyState(StackPane placeholder, Node chartBody, boolean empty, RenderContext ctx) {
        if (placeholder.getProperties().get("openui.empty.label") instanceof Label lbl) {
            String nextText = ctx != null && ctx.isStreaming() ? "[ AWAITING DATA ]" : "[ NO DATA ]";
            if (!nextText.equals(lbl.getText())) lbl.setText(nextText);
        }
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
        if (yLabel != null && !yLabel.isBlank() && xLabel != null && !xLabel.isBlank()) {
            sb.append(" (").append(yLabel.trim()).append(" by ").append(xLabel.trim()).append(')');
        } else if (yLabel != null && !yLabel.isBlank()) {
            sb.append(" (").append(yLabel.trim()).append(')');
        } else if (xLabel != null && !xLabel.isBlank()) {
            sb.append(" (").append(xLabel.trim()).append(')');
        }
        if (data == null || !data.hasSamples()) {
            return sb.append(streaming ? ", awaiting data" : ", no data").toString();
        }
        int seriesCount = data.series().size();
        sb.append(", ").append(seriesCount).append(seriesCount == 1 ? " series: " : " series: ");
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
                sb.append(data.labels().get(i)).append(' ').append(ComponentSupport.formatNumber(v));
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

    /** Builds a concise, data-driven screen-reader summary for 1D charts (pie, donut, radial, stacked bar). */
    public static String describe1D(String chartType, List<SliceData> slices, boolean showPercent, boolean streaming) {
        if (slices == null || slices.isEmpty()) {
            return chartType + (streaming ? ", awaiting data" : ", no data");
        }
        double total = slices.stream().mapToDouble(SliceData::value).sum();
        if (showPercent && total <= 0) {
            return chartType + (streaming ? ", awaiting data" : ", no data");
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
        if (yLabel != null && !yLabel.isBlank() && xLabel != null && !xLabel.isBlank()) {
            sb.append(" (").append(yLabel.trim()).append(" vs ").append(xLabel.trim()).append(')');
        } else if (yLabel != null && !yLabel.isBlank()) {
            sb.append(" (").append(yLabel.trim()).append(')');
        } else if (xLabel != null && !xLabel.isBlank()) {
            sb.append(" (").append(xLabel.trim()).append(')');
        }
        if (datasets == null || datasets.isEmpty() || datasets.stream().allMatch(ds -> ds.points().isEmpty())) {
            return sb.append(streaming ? ", awaiting data" : ", no data").toString();
        }
        int seriesCount = datasets.size();
        sb.append(", ").append(seriesCount).append(seriesCount == 1 ? " series: " : " series: ");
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
