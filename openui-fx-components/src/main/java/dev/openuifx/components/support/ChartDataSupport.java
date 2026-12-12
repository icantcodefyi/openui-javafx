package dev.openuifx.components.support;

import dev.openuifx.api.Props;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Normalizes OpenUI chart props across standard, tabular (Query), and legacy Slice/Point formats.
 */
public final class ChartDataSupport {

    public record SeriesData(String category, List<Double> values) {}
    public record SliceData(String category, double value) {}
    public record ScatterPoint(double x, double y, Double z) {}
    public record ScatterSeriesData(String name, List<ScatterPoint> points) {}
    public record Chart2D(List<String> labels, List<SeriesData> series) {}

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

    /** Builds a clean horizontal legend bar using Theme.palette() colors. */
    public static FlowPane buildLegend(List<String> names, RenderContext ctx) {
        FlowPane legend = new FlowPane(12, 6);
        legend.getStyleClass().add("openui-chart-legend");
        legend.setAlignment(Pos.CENTER);
        updateLegend(legend, names, ctx);
        return legend;
    }

    public static void updateLegend(FlowPane legend, List<String> names, RenderContext ctx) {
        List<Node> items = new ArrayList<>(names.size());
        for (int i = 0; i < names.size(); i++) {
            Color c = ComponentSupport.paletteColor(ctx, i);
            Circle dot = new Circle(4.5, c);
            Label lbl = new Label(names.get(i));
            lbl.getStyleClass().add("openui-chart-legend-label");
            HBox item = new HBox(5, dot, lbl);
            item.setAlignment(Pos.CENTER_LEFT);
            items.add(item);
        }
        legend.getChildren().setAll(items);
    }

    /** Builds CSS inline style overrides for javafx.scene.chart series colors from Theme.palette(). */
    public static void applySeriesColorsToChart(javafx.scene.chart.Chart chart, RenderContext ctx) {
        List<String> pal = ComponentSupport.palette(ctx);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(pal.size(), 8); i++) {
            sb.append("CHART_COLOR_").append(i + 1).append(": ").append(pal.get(i)).append("; ");
        }
        chart.setStyle(sb.toString());
    }
}
