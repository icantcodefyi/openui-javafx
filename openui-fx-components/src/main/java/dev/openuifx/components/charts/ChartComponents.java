package dev.openuifx.components.charts;

import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ChartDataSupport;
import dev.openuifx.components.support.ComponentFonts;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.PlotterMotion;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.chart.AreaChart;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.PieChart;
import javafx.scene.chart.ScatterChart;
import javafx.scene.chart.StackedBarChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.ArcType;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * All 13 OpenUI Chart components styled with an Instrument / Plotter-Pen aesthetic:
 * 2D: BarChart, LineChart, AreaChart, RadarChart, HorizontalBarChart, Series
 * 1D: PieChart, RadialChart, SingleStackedBarChart, Slice
 * Scatter: ScatterChart, ScatterSeries, Point
 */
public final class ChartComponents {

    private ChartComponents() {}

    public static void register(ComponentRegistry registry) {
        // 2D Charts
        registry.register("BarChart", new BarChartComponent());
        registry.register("LineChart", new LineChartComponent());
        registry.register("AreaChart", new AreaChartComponent());
        registry.register("RadarChart", new RadarChartComponent());
        registry.register("HorizontalBarChart", new HorizontalBarChartComponent());
        registry.register("Series", new DataMarkerComponent("Series"));
        // 1D Charts
        registry.register("PieChart", new PieChartComponent());
        registry.register("RadialChart", new RadialChartComponent());
        registry.register("SingleStackedBarChart", new SingleStackedBarChartComponent());
        registry.register("Slice", new DataMarkerComponent("Slice"));
        // Scatter Charts
        registry.register("ScatterChart", new ScatterChartComponent());
        registry.register("ScatterSeries", new DataMarkerComponent("ScatterSeries"));
        registry.register("Point", new DataMarkerComponent("Point"));
    }

    // ── Shared helpers ───────────────────────────────────────────────────────

    private static String summarize2D(ChartDataSupport.Chart2D data, String xLabel, String yLabel, String fallback) {
        if (yLabel != null && !yLabel.isBlank()) {
            return (xLabel != null && !xLabel.isBlank()) ? (yLabel + " BY " + xLabel) : yLabel;
        }
        if (!data.series().isEmpty()) {
            return data.series().stream()
                    .map(ChartDataSupport.SeriesData::category)
                    .filter(s -> s != null && !s.isBlank())
                    .limit(3)
                    .collect(Collectors.joining(" / "));
        }
        return fallback;
    }

    private static String summarize1D(List<ChartDataSupport.SliceData> slices, String fallback) {
        if (slices.isEmpty()) return fallback;
        String joined = slices.stream()
                .map(ChartDataSupport.SliceData::category)
                .filter(s -> s != null && !s.isBlank())
                .limit(4)
                .collect(Collectors.joining(" · "));
        return joined.isEmpty() ? fallback : joined;
    }

    private static <X, Y> XYChart<X, Y> configureBars(XYChart<X, Y> chart, CategoryAxis categories) {
        // Scale the gutter with the category slot, including when the host window resizes.
        var gap = categories.categorySpacingProperty().multiply(chart.getXAxis() == categories ? 0.36 : 0.20);
        if (chart instanceof BarChart<?, ?> bars) bars.categoryGapProperty().bind(gap);
        if (chart instanceof StackedBarChart<?, ?> bars) bars.categoryGapProperty().bind(gap);
        chart.setAnimated(false);
        chart.getStyleClass().add("openui-chart");
        return chart;
    }

    /** A measured, unmanaged readout cannot impose a minimum size on a short bar. */
    private static final class ValueBar extends StackPane {
        private final Text readout;

        ValueBar(double value, Color fill) {
            readout = new Text(ComponentSupport.formatNumber(value));
            readout.setFont(Font.font(ComponentFonts.MONO_FAMILY, FontWeight.MEDIUM, 11));
            readout.setFill(ChartDataSupport.contrastInkFor(fill));
            readout.setManaged(false);
            readout.setMouseTransparent(true);
            AccessibilitySupport.markDecorative(readout);
            getChildren().add(readout);
        }

        @Override protected void layoutChildren() {
            var bounds = readout.getLayoutBounds();
            boolean fits = getWidth() >= bounds.getWidth() + 8 && getHeight() >= bounds.getHeight() + 4;
            readout.setVisible(fits);
            if (fits) readout.relocate(Math.round((getWidth() - bounds.getWidth()) / 2),
                    Math.round((getHeight() - bounds.getHeight()) / 2));
        }
    }

    private record ChartInputs(ChartDataSupport.Chart2D data, String xLabel, String yLabel, double height,
                               List<String> palette, boolean dark, Locale numberLocale) {}

    private record SliceInputs(List<ChartDataSupport.SliceData> slices, String variant, String appearance,
                               List<String> palette, boolean dark, Locale numberLocale) {}

    private record ScatterInputs(List<ChartDataSupport.ScatterSeriesData> datasets, String xLabel, String yLabel,
                                 List<String> palette, boolean dark) {}

    private static boolean canUpdateSeriesInPlace(XYChart<String, Number> chart, List<String> categories,
                                                  List<ChartDataSupport.SeriesData> series) {
        if (chart instanceof BarChart<?, ?> || chart instanceof StackedBarChart<?, ?>) return false;
        var existing = chart.getData();
        if (existing == null || existing.size() != series.size()) return false;
        for (int s = 0; s < series.size(); s++) {
            var fxSeries = existing.get(s);
            var nextSeries = series.get(s);
            if (!Objects.equals(fxSeries.getName(), nextSeries.category())) return false;
            int validCount = 0;
            for (int i = 0; i < categories.size() && i < nextSeries.values().size(); i++) {
                if (nextSeries.values().get(i) != null) validCount++;
            }
            if (fxSeries.getData().size() != validCount) return false;
            int idx = 0;
            for (int i = 0; i < categories.size() && i < nextSeries.values().size(); i++) {
                if (nextSeries.values().get(i) != null) {
                    if (!Objects.equals(fxSeries.getData().get(idx).getXValue(), categories.get(i))) return false;
                    idx++;
                }
            }
        }
        return true;
    }

    private static void populateCategoryNumberChart(
            XYChart<String, Number> chart,
            ChartDataSupport.Chart2D data,
            String xLabel,
            String yLabel,
            double height,
            RenderContext ctx
    ) {
        // Replacing the series recreates every point, legend entry and bar readout.
        var prev = (ChartInputs) chart.getProperties().get(ChartInputs.class);
        var palette = List.copyOf(ComponentSupport.palette(ctx));
        boolean dark = ComponentSupport.isDark(ctx);
        var inputs = new ChartInputs(data, xLabel, yLabel, height, palette,
                dark, Locale.getDefault(Locale.Category.FORMAT));
        if (inputs.equals(prev)) return;

        CategoryAxis xAxis = (CategoryAxis) chart.getXAxis();
        NumberAxis yAxis = (NumberAxis) chart.getYAxis();
        String nextX = xLabel != null && !xLabel.isBlank() ? xLabel.toUpperCase(Locale.ROOT) : null;
        String nextY = yLabel != null && !yLabel.isBlank() ? yLabel.toUpperCase(Locale.ROOT) : null;
        if (!Objects.equals(xAxis.getLabel(), nextX)) xAxis.setLabel(nextX);
        if (!Objects.equals(yAxis.getLabel(), nextY)) yAxis.setLabel(nextY);
        xAxis.setAnimated(false);
        yAxis.setAnimated(false);

        List<String> categories = data.labels();
        if (!Objects.equals(new ArrayList<>(xAxis.getCategories()), categories)) {
            xAxis.setCategories(FXCollections.observableArrayList(categories));
        }

        if (canUpdateSeriesInPlace(chart, categories, data.series())) {
            var existing = chart.getData();
            for (int s = 0; s < data.series().size(); s++) {
                var fxData = existing.get(s).getData();
                var vals = data.series().get(s).values();
                int idx = 0;
                for (int i = 0; i < categories.size() && i < vals.size(); i++) {
                    Double v = vals.get(i);
                    if (v != null) {
                        var pt = fxData.get(idx++);
                        if (!Objects.equals(pt.getYValue(), v)) pt.setYValue(v);
                    }
                }
            }
        } else {
            ObservableList<XYChart.Series<String, Number>> fxSeriesList = FXCollections.observableArrayList();
            for (ChartDataSupport.SeriesData s : data.series()) {
                XYChart.Series<String, Number> fxSeries = new XYChart.Series<>();
                fxSeries.setName(s.category());
                for (int i = 0; i < categories.size() && i < s.values().size(); i++) {
                    Double v = s.values().get(i);
                    if (v != null) {
                        XYChart.Data<String, Number> point = new XYChart.Data<>(categories.get(i), v);
                        if (chart instanceof BarChart<?, ?> || chart instanceof StackedBarChart<?, ?>) {
                            point.setNode(new ValueBar(v, ComponentSupport.paletteColor(ctx, fxSeriesList.size())));
                        }
                        fxSeries.getData().add(point);
                    }
                }
                fxSeriesList.add(fxSeries);
            }
            chart.setData(fxSeriesList);
        }

        boolean showLegend = chart.getData().size() != 1 || !chart.getData().get(0).getName().equalsIgnoreCase(yLabel);
        if (chart.isLegendVisible() != showLegend) chart.setLegendVisible(showLegend);
        double h = height > 0 ? height : 260;
        if (chart.getPrefHeight() != h) chart.setPrefHeight(h);
        double minH = Math.min(190, h);
        if (chart.getMinHeight() != minH) chart.setMinHeight(minH);
        if (prev == null || prev.dark() != dark || !prev.palette().equals(palette)) {
            ChartDataSupport.applySeriesColorsToChart(chart, ctx);
        }
        chart.getProperties().put(ChartInputs.class, inputs);
    }

    // ── 34. BarChart ─────────────────────────────────────────────────────────

    public static final class BarChartComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(8);
            box.getStyleClass().add("openui-chart-container");
            String variant = ComponentSupport.str(node.props(), "variant", "grouped");
            XYChart<String, Number> chart = buildBarChart(variant);
            StackPane empty = ChartDataSupport.buildEmptyPlaceholder(180);
            Label caption = ChartDataSupport.buildCaption(box);

            box.getChildren().addAll(chart, empty, caption);
            box.getProperties().put("openui.bar.chart", chart);
            box.getProperties().put("openui.bar.empty", empty);
            box.getProperties().put("openui.bar.caption", caption);
            update(box, node, ctx);
            PlotterMotion.animateEntrance(box, ctx);
            return box;
        }

        private XYChart<String, Number> buildBarChart(String variant) {
            CategoryAxis x = new CategoryAxis();
            NumberAxis y = new NumberAxis();
            XYChart<String, Number> chart = "stacked".equalsIgnoreCase(variant)
                    ? new StackedBarChart<>(x, y)
                    : new BarChart<>(x, y);
            return configureBars(chart, x);
        }

        @Override
        @SuppressWarnings("unchecked")
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            String variant = ComponentSupport.str(node.props(), "variant", "grouped").toLowerCase(Locale.ROOT);
            XYChart<String, Number> chart = (XYChart<String, Number>) box.getProperties().get("openui.bar.chart");
            if (chart == null || "stacked".equals(variant) != (chart instanceof StackedBarChart<?, ?>)) return false;
            StackPane empty = (StackPane) box.getProperties().get("openui.bar.empty");
            Label caption = (Label) box.getProperties().get("openui.bar.caption");

            ChartDataSupport.Chart2D data = ChartDataSupport.extract2D(node.props());
            String xl = ComponentSupport.strOrNull(node.props(), "xLabel");
            String yl = ComponentSupport.strOrNull(node.props(), "yLabel");
            boolean isEmpty = !data.hasSamples();

            ChartDataSupport.setEmptyState(empty, chart, isEmpty, ctx);
            if (!isEmpty) {
                populateCategoryNumberChart(chart, data, xl, yl, ComponentSupport.num(node.props(), "height", 260), ctx);
            }
            ChartDataSupport.updateCaption(caption, box, summarize2D(data, xl, yl, "BAR PLOT"));
            String desc = ChartDataSupport.describe2D(
                    "stacked".equals(variant) ? "Stacked bar chart" : "Bar chart",
                    data, xl, yl, ctx != null && ctx.isStreaming());
            AccessibilitySupport.setAccessibleText(box, desc);
            AccessibilitySupport.setAccessibleText(chart, desc);
            return true;
        }
    }

    // ── 35. LineChart ────────────────────────────────────────────────────────

    public static final class LineChartComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(8);
            box.getStyleClass().add("openui-chart-container");
            LineChart<String, Number> chart = new LineChart<>(new CategoryAxis(), new NumberAxis());
            chart.setAnimated(false);
            chart.setCreateSymbols(true);
            chart.getStyleClass().add("openui-chart");
            StackPane empty = ChartDataSupport.buildEmptyPlaceholder(180);
            Label caption = ChartDataSupport.buildCaption(box);

            box.getChildren().addAll(chart, empty, caption);
            box.getProperties().put("openui.line.chart", chart);
            box.getProperties().put("openui.line.empty", empty);
            box.getProperties().put("openui.line.caption", caption);
            update(box, node, ctx);
            PlotterMotion.animateEntrance(box, ctx);
            return box;
        }

        @Override
        @SuppressWarnings("unchecked")
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            LineChart<String, Number> chart = (LineChart<String, Number>) box.getProperties().get("openui.line.chart");
            StackPane empty = (StackPane) box.getProperties().get("openui.line.empty");
            Label caption = (Label) box.getProperties().get("openui.line.caption");
            if (chart == null) return false;

            ChartDataSupport.Chart2D data = ChartDataSupport.extract2D(node.props());
            String xl = ComponentSupport.strOrNull(node.props(), "xLabel");
            String yl = ComponentSupport.strOrNull(node.props(), "yLabel");
            boolean isEmpty = !data.hasSamples();

            ChartDataSupport.setEmptyState(empty, chart, isEmpty, ctx);
            if (!isEmpty) {
                populateCategoryNumberChart(chart, data, xl, yl, ComponentSupport.num(node.props(), "height", 260), ctx);
            }
            ChartDataSupport.updateCaption(caption, box, summarize2D(data, xl, yl, "LINE TRACE"));
            String desc = ChartDataSupport.describe2D(
                    "Line chart", data, xl, yl, ctx != null && ctx.isStreaming());
            AccessibilitySupport.setAccessibleText(box, desc);
            AccessibilitySupport.setAccessibleText(chart, desc);
            return true;
        }
    }

    // ── 36. AreaChart ────────────────────────────────────────────────────────

    public static final class AreaChartComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(8);
            box.getStyleClass().add("openui-chart-container");
            AreaChart<String, Number> chart = new AreaChart<>(new CategoryAxis(), new NumberAxis());
            chart.setAnimated(false);
            chart.setCreateSymbols(true);
            chart.getStyleClass().add("openui-chart");
            StackPane empty = ChartDataSupport.buildEmptyPlaceholder(180);
            Label caption = ChartDataSupport.buildCaption(box);

            box.getChildren().addAll(chart, empty, caption);
            box.getProperties().put("openui.area.chart", chart);
            box.getProperties().put("openui.area.empty", empty);
            box.getProperties().put("openui.area.caption", caption);
            update(box, node, ctx);
            PlotterMotion.animateEntrance(box, ctx);
            return box;
        }

        @Override
        @SuppressWarnings("unchecked")
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            AreaChart<String, Number> chart = (AreaChart<String, Number>) box.getProperties().get("openui.area.chart");
            StackPane empty = (StackPane) box.getProperties().get("openui.area.empty");
            Label caption = (Label) box.getProperties().get("openui.area.caption");
            if (chart == null) return false;

            ChartDataSupport.Chart2D data = ChartDataSupport.extract2D(node.props());
            String xl = ComponentSupport.strOrNull(node.props(), "xLabel");
            String yl = ComponentSupport.strOrNull(node.props(), "yLabel");
            boolean isEmpty = !data.hasSamples();

            ChartDataSupport.setEmptyState(empty, chart, isEmpty, ctx);
            if (!isEmpty) {
                populateCategoryNumberChart(chart, data, xl, yl, ComponentSupport.num(node.props(), "height", 260), ctx);
            }
            ChartDataSupport.updateCaption(caption, box, summarize2D(data, xl, yl, "AREA DISTRIBUTION"));
            String desc = ChartDataSupport.describe2D(
                    "Area chart", data, xl, yl, ctx != null && ctx.isStreaming());
            AccessibilitySupport.setAccessibleText(box, desc);
            AccessibilitySupport.setAccessibleText(chart, desc);
            return true;
        }
    }

    // ── 37. HorizontalBarChart ───────────────────────────────────────────────

    public static final class HorizontalBarChartComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(8);
            box.getStyleClass().add("openui-chart-container");
            String variant = ComponentSupport.str(node.props(), "variant", "grouped");
            NumberAxis xAxis = new NumberAxis();
            CategoryAxis yAxis = new CategoryAxis();
            XYChart<Number, String> chart = "stacked".equalsIgnoreCase(variant)
                    ? new StackedBarChart<>(xAxis, yAxis)
                    : new BarChart<>(xAxis, yAxis);
            configureBars(chart, yAxis);
            StackPane empty = ChartDataSupport.buildEmptyPlaceholder(180);
            Label caption = ChartDataSupport.buildCaption(box);

            box.getChildren().addAll(chart, empty, caption);
            box.getProperties().put("openui.hbar.chart", chart);
            box.getProperties().put("openui.hbar.empty", empty);
            box.getProperties().put("openui.hbar.caption", caption);
            update(box, node, ctx);
            PlotterMotion.animateEntrance(box, ctx);
            return box;
        }

        @Override
        @SuppressWarnings("unchecked")
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            String variant = ComponentSupport.str(node.props(), "variant", "grouped").toLowerCase(Locale.ROOT);
            XYChart<Number, String> chart = (XYChart<Number, String>) box.getProperties().get("openui.hbar.chart");
            if (chart == null || "stacked".equals(variant) != (chart instanceof StackedBarChart<?, ?>)) return false;
            StackPane empty = (StackPane) box.getProperties().get("openui.hbar.empty");
            Label caption = (Label) box.getProperties().get("openui.hbar.caption");

            ChartDataSupport.Chart2D data = ChartDataSupport.extract2D(node.props());
            String xl = ComponentSupport.strOrNull(node.props(), "xLabel");
            String yl = ComponentSupport.strOrNull(node.props(), "yLabel");
            boolean isEmpty = !data.hasSamples();

            ChartDataSupport.setEmptyState(empty, chart, isEmpty, ctx);
            if (!isEmpty) {
                var inputs = new ChartInputs(data, xl, yl, 0, List.copyOf(ComponentSupport.palette(ctx)),
                        ComponentSupport.isDark(ctx), Locale.getDefault(Locale.Category.FORMAT));
                if (!inputs.equals(chart.getProperties().get(ChartInputs.class))) {
                    NumberAxis xAxis = (NumberAxis) chart.getXAxis();
                    CategoryAxis yAxis = (CategoryAxis) chart.getYAxis();
                    xAxis.setAnimated(false);
                    yAxis.setAnimated(false);
                    xAxis.setLabel(xl != null && !xl.isBlank() ? xl.toUpperCase(Locale.ROOT) : null);
                    yAxis.setLabel(yl != null && !yl.isBlank() ? yl.toUpperCase(Locale.ROOT) : null);

                    List<String> categories = data.labels();
                    if (!Objects.equals(new ArrayList<>(yAxis.getCategories()), categories)) {
                        yAxis.setCategories(FXCollections.observableArrayList(categories));
                    }

                    ObservableList<XYChart.Series<Number, String>> fxSeriesList = FXCollections.observableArrayList();
                    for (ChartDataSupport.SeriesData s : data.series()) {
                        XYChart.Series<Number, String> fxSeries = new XYChart.Series<>();
                        fxSeries.setName(s.category());
                        for (int i = 0; i < categories.size() && i < s.values().size(); i++) {
                            Double v = s.values().get(i);
                            if (v != null) {
                                XYChart.Data<Number, String> point = new XYChart.Data<>(v, categories.get(i));
                                point.setNode(new ValueBar(v, ComponentSupport.paletteColor(ctx, fxSeriesList.size())));
                                fxSeries.getData().add(point);
                            }
                        }
                        fxSeriesList.add(fxSeries);
                    }
                    chart.setData(fxSeriesList);
                    chart.setLegendVisible(fxSeriesList.size() != 1 || !fxSeriesList.get(0).getName().equalsIgnoreCase(xl));
                    chart.setPrefHeight(Math.max(220, categories.size() * 38 + 76));
                    ChartDataSupport.applySeriesColorsToChart(chart, ctx);
                    chart.getProperties().put(ChartInputs.class, inputs);
                }
            }
            ChartDataSupport.updateCaption(caption, box, summarize2D(data, yl, xl, "HORIZONTAL BAR"));
            String desc = ChartDataSupport.describe2D(
                    "stacked".equals(variant) ? "Horizontal stacked bar chart" : "Horizontal bar chart",
                    data, yl, xl, ctx != null && ctx.isStreaming());
            AccessibilitySupport.setAccessibleText(box, desc);
            AccessibilitySupport.setAccessibleText(chart, desc);
            return true;
        }
    }

    // ── 38. RadarChart (Canvas — Plotter web + directional non-overlapping labels) ─

    public static final class RadarChartComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(8);
            box.getStyleClass().add("openui-chart-container");
            box.setAlignment(Pos.CENTER);

            Canvas canvas = new Canvas(380, 260);
            StackPane holder = new StackPane(canvas);
            holder.setMinHeight(240);
            holder.setPrefHeight(260);
            FlowPane legend = ChartDataSupport.buildLegend(List.of(), ctx);
            VBox body = new VBox(6, holder, legend);
            body.setAlignment(Pos.CENTER);

            StackPane empty = ChartDataSupport.buildEmptyPlaceholder(180);
            Label caption = ChartDataSupport.buildCaption(box);

            box.getChildren().addAll(body, empty, caption);
            box.getProperties().put("openui.radar.canvas", canvas);
            box.getProperties().put("openui.radar.legend", legend);
            box.getProperties().put("openui.radar.body", body);
            box.getProperties().put("openui.radar.empty", empty);
            box.getProperties().put("openui.radar.caption", caption);
            update(box, node, ctx);
            PlotterMotion.animateEntrance(box, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            Canvas canvas = (Canvas) box.getProperties().get("openui.radar.canvas");
            FlowPane legend = (FlowPane) box.getProperties().get("openui.radar.legend");
            VBox body = (VBox) box.getProperties().get("openui.radar.body");
            StackPane empty = (StackPane) box.getProperties().get("openui.radar.empty");
            Label caption = (Label) box.getProperties().get("openui.radar.caption");
            if (canvas == null || legend == null) return false;

            ChartDataSupport.Chart2D data = ChartDataSupport.extract2D(node.props());
            boolean isEmpty = data.labels().size() < 3 || !data.hasSamples();
            ChartDataSupport.setEmptyState(empty, body, isEmpty, ctx);
            if (!isEmpty) {
                var inputs = new ChartInputs(data, null, null, 0, List.copyOf(ComponentSupport.palette(ctx)),
                        ComponentSupport.isDark(ctx), Locale.getDefault(Locale.Category.FORMAT));
                if (!inputs.equals(canvas.getProperties().get(ChartInputs.class))) {
                    canvas.getProperties().put(ChartInputs.class, inputs);
                    drawRadar(canvas, data, ctx);
                    List<String> names = data.series().stream().map(ChartDataSupport.SeriesData::category).toList();
                    ChartDataSupport.updateLegend(legend, names, ctx, true);
                }
            }
            ChartDataSupport.updateCaption(caption, box, summarize2D(data, null, null, "RADAR PROFILE"));
            String desc = ChartDataSupport.describe2D(
                    "Radar chart", data, null, null, ctx != null && ctx.isStreaming());
            canvas.setAccessibleRole(AccessibleRole.IMAGE_VIEW);
            AccessibilitySupport.setAccessibleText(box, desc);
            AccessibilitySupport.setAccessibleText(canvas, desc);
            return true;
        }

        private void drawRadar(Canvas canvas, ChartDataSupport.Chart2D data, RenderContext ctx) {
            GraphicsContext gc = canvas.getGraphicsContext2D();
            double w = canvas.getWidth();
            double h = canvas.getHeight();
            gc.clearRect(0, 0, w, h);

            List<String> labels = data.labels();
            int n = labels.size();
            if (n < 3) return;

            double maxVal = 1.0;
            for (ChartDataSupport.SeriesData s : data.series()) {
                for (Double v : s.values()) {
                    if (v != null && v > maxVal) maxVal = v;
                }
            }

            double cx = w / 2.0;
            double cy = h / 2.0 + 4.0;
            double radius = Math.min(w * 0.27, h * 0.34);
            Color gridColor = ComponentSupport.themeBorder(ctx);
            Color textColor = ComponentSupport.themeMuted(ctx);
            Color surfaceColor = ComponentSupport.themeSurface(ctx);

            // Concentric polygon web rings (inner dotted, outer solid hairline)
            int rings = 4;
            gc.setStroke(gridColor);
            gc.setLineWidth(0.85);
            for (int r = 1; r <= rings; r++) {
                double rad = radius * r / rings;
                double[] xs = new double[n];
                double[] ys = new double[n];
                for (int i = 0; i < n; i++) {
                    double angle = -Math.PI / 2 + (2 * Math.PI * i / n);
                    xs[i] = cx + Math.cos(angle) * rad;
                    ys[i] = cy + Math.sin(angle) * rad;
                }
                if (r < rings) gc.setLineDashes(2, 3);
                else gc.setLineDashes();
                gc.strokePolygon(xs, ys, n);
            }

            // Spokes & directionally-aligned uppercase mono labels (zero vertex overlap)
            gc.setLineDashes(2, 3);
            gc.setFont(Font.font(ComponentFonts.MONO_FAMILY, FontWeight.MEDIUM, 10.5));
            gc.setFill(textColor);
            for (int i = 0; i < n; i++) {
                double angle = -Math.PI / 2 + (2 * Math.PI * i / n);
                double cos = Math.cos(angle);
                double sin = Math.sin(angle);
                double ex = cx + cos * radius;
                double ey = cy + sin * radius;
                gc.strokeLine(cx, cy, ex, ey);

                double pad = 14.0;
                double lx = cx + cos * (radius + pad);
                double ly = cy + sin * (radius + pad);
                if (cos > 0.22) {
                    gc.setTextAlign(TextAlignment.LEFT);
                    ly += 3.5;
                } else if (cos < -0.22) {
                    gc.setTextAlign(TextAlignment.RIGHT);
                    ly += 3.5;
                } else {
                    gc.setTextAlign(TextAlignment.CENTER);
                    ly += (sin < 0 ? -2.0 : 10.0);
                }
                gc.fillText(labels.get(i).toUpperCase(Locale.ROOT), lx, ly);
            }
            gc.setLineDashes();

            // Series polygons — 1.5px plotter lines + hollow square markers
            for (int si = 0; si < data.series().size(); si++) {
                ChartDataSupport.SeriesData s = data.series().get(si);
                Color color = ComponentSupport.paletteColor(ctx, si);
                double[] xs = new double[n];
                double[] ys = new double[n];
                for (int i = 0; i < n; i++) {
                    double val = (i < s.values().size() && s.values().get(i) != null) ? s.values().get(i) : 0.0;
                    double frac = Math.max(0.0, Math.min(1.0, val / maxVal));
                    double angle = -Math.PI / 2 + (2 * Math.PI * i / n);
                    xs[i] = cx + Math.cos(angle) * (radius * frac);
                    ys[i] = cy + Math.sin(angle) * (radius * frac);
                }
                gc.setFill(color.deriveColor(0, 1, 1, 0.13));
                gc.fillPolygon(xs, ys, n);
                gc.setStroke(color);
                gc.setLineWidth(1.5);
                gc.strokePolygon(xs, ys, n);

                // Hollow square markers
                double sq = 6.0;
                for (int i = 0; i < n; i++) {
                    gc.setFill(surfaceColor);
                    gc.fillRect(xs[i] - sq / 2.0, ys[i] - sq / 2.0, sq, sq);
                    gc.setStroke(color);
                    gc.setLineWidth(1.5);
                    gc.strokeRect(xs[i] - sq / 2.0, ys[i] - sq / 2.0, sq, sq);
                }
            }
        }
    }

    // ── 39. PieChart (FX PieChart + Canvas for donut/semiCircular) ───────────

    public static final class PieChartComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(8);
            box.getStyleClass().add("openui-chart-container");
            box.setAlignment(Pos.CENTER);

            StackPane empty = ChartDataSupport.buildEmptyPlaceholder(180);
            Label caption = ChartDataSupport.buildCaption(box);
            box.getChildren().addAll(empty, caption);
            box.getProperties().put("openui.pie.empty", empty);
            box.getProperties().put("openui.pie.caption", caption);
            update(box, node, ctx);
            PlotterMotion.animateEntrance(box, ctx);
            return box;
        }

        // Preserve the keyed container and caption when a donut variant arrives after the data.
        private void installBody(VBox box, boolean useNativePie, String appearance, RenderContext ctx) {
            Node previous = (Node) box.getProperties().remove("openui.pie.body");
            if (previous != null) box.getChildren().remove(previous);
            box.getProperties().remove("openui.pie.fxchart");
            box.getProperties().remove("openui.pie.canvas");
            box.getProperties().remove("openui.pie.legend");
            box.getProperties().put("openui.pie.native", useNativePie);
            if (useNativePie) {
                PieChart chart = new PieChart();
                chart.setAnimated(false);
                chart.setLabelsVisible(true);
                chart.setPrefHeight(250);
                chart.getStyleClass().add("openui-chart");
                box.getChildren().add(0, chart);
                box.getProperties().put("openui.pie.fxchart", chart);
                box.getProperties().put("openui.pie.body", chart);
            } else {
                Canvas canvas = new Canvas(300, "semicircular".equals(appearance) ? 175 : 220);
                FlowPane legend = ChartDataSupport.buildLegend(List.of(), ctx);
                VBox body = new VBox(8, canvas, legend);
                body.setAlignment(Pos.CENTER);
                box.getChildren().add(0, body);
                box.getProperties().put("openui.pie.canvas", canvas);
                box.getProperties().put("openui.pie.legend", legend);
                box.getProperties().put("openui.pie.body", body);
            }
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            String variant = ComponentSupport.str(node.props(), "variant", "pie").toLowerCase(Locale.ROOT);
            String appearance = ComponentSupport.str(node.props(), "appearance", "circular").toLowerCase(Locale.ROOT);
            boolean wantNative = "pie".equals(variant) && "circular".equals(appearance);
            if (!Objects.equals(box.getProperties().get("openui.pie.native"), wantNative)) {
                installBody(box, wantNative, appearance, ctx);
            }

            Node body = (Node) box.getProperties().get("openui.pie.body");
            StackPane empty = (StackPane) box.getProperties().get("openui.pie.empty");
            Label caption = (Label) box.getProperties().get("openui.pie.caption");

            List<ChartDataSupport.SliceData> slices = ChartDataSupport.extract1D(node.props());
            double total = slices.stream().mapToDouble(ChartDataSupport.SliceData::value).sum();
            boolean isEmpty = slices.isEmpty() || total <= 0;

            ChartDataSupport.setEmptyState(empty, body, isEmpty, ctx);
            if (!isEmpty) {
                var inputs = new SliceInputs(slices, variant, appearance, List.copyOf(ComponentSupport.palette(ctx)),
                        ComponentSupport.isDark(ctx), Locale.getDefault(Locale.Category.FORMAT));
                if (!inputs.equals(body.getProperties().get(SliceInputs.class))) {
                    body.getProperties().put(SliceInputs.class, inputs);
                    if (wantNative) {
                        PieChart chart = (PieChart) box.getProperties().get("openui.pie.fxchart");
                        ObservableList<PieChart.Data> fxData = FXCollections.observableArrayList();
                        for (ChartDataSupport.SliceData s : slices) {
                            fxData.add(new PieChart.Data(s.category(), s.value()));
                        }
                        chart.setData(fxData);
                        ChartDataSupport.applySeriesColorsToChart(chart, ctx);
                    } else {
                        Canvas canvas = (Canvas) box.getProperties().get("openui.pie.canvas");
                        FlowPane legend = (FlowPane) box.getProperties().get("openui.pie.legend");
                        boolean isDonut = "donut".equals(variant);
                        boolean isSemi = "semicircular".equals(appearance);
                        drawPieCanvas(canvas, slices, isDonut, isSemi, ctx);

                        List<String> legendNames = new ArrayList<>(slices.size());
                        for (ChartDataSupport.SliceData s : slices) {
                            String pct = String.format(" (%.0f%%)", (s.value() / total) * 100.0);
                            legendNames.add(s.category() + pct);
                        }
                        ChartDataSupport.updateLegend(legend, legendNames, ctx, false);
                    }
                }
            }
            ChartDataSupport.updateCaption(caption, box, summarize1D(slices, "PROPORTION SHARE"));
            String chartLabel = "donut".equals(variant) ? "Donut chart" : "Pie chart";
            String desc = ChartDataSupport.describe1D(chartLabel, slices, true, ctx != null && ctx.isStreaming());
            AccessibilitySupport.setAccessibleText(box, desc);
            if (wantNative) {
                PieChart chart = (PieChart) box.getProperties().get("openui.pie.fxchart");
                AccessibilitySupport.setAccessibleText(chart, desc);
            } else {
                Canvas canvas = (Canvas) box.getProperties().get("openui.pie.canvas");
                canvas.setAccessibleRole(AccessibleRole.IMAGE_VIEW);
                AccessibilitySupport.setAccessibleText(canvas, desc);
            }
            return true;
        }

        private void drawPieCanvas(Canvas canvas, List<ChartDataSupport.SliceData> slices,
                                   boolean donut, boolean semi, RenderContext ctx) {
            GraphicsContext gc = canvas.getGraphicsContext2D();
            double w = canvas.getWidth();
            double h = canvas.getHeight();
            gc.clearRect(0, 0, w, h);

            double total = slices.stream().mapToDouble(ChartDataSupport.SliceData::value).sum();
            if (slices.isEmpty() || total <= 0) return;

            double diameter = semi ? Math.min(w - 28, (h - 20) * 2) : Math.min(w, h) - 24;
            double x = (w - diameter) / 2.0;
            double y = semi ? (h - diameter / 2.0 - 10) : (h - diameter) / 2.0;
            double cx = w / 2.0;
            double cy = y + diameter / 2.0;
            double r = diameter / 2.0;
            double totalSweep = semi ? 180.0 : 360.0;
            double startAngle = semi ? 180.0 : 90.0;
            Color surface = ComponentSupport.themeSurface(ctx);

            for (int i = 0; i < slices.size(); i++) {
                double sweep = (slices.get(i).value() / total) * totalSweep;
                gc.setFill(ComponentSupport.paletteColor(ctx, i));
                gc.fillArc(x, y, diameter, diameter, startAngle, -sweep, ArcType.ROUND);
                startAngle -= sweep;
            }

            // Crisp surface-colored hairline dividers between slices
            gc.setStroke(surface);
            gc.setLineWidth(1.5);
            double divAngle = semi ? 180.0 : 90.0;
            for (int i = 0; i < slices.size(); i++) {
                double rad = Math.toRadians(divAngle);
                gc.strokeLine(cx, cy, cx + Math.cos(rad) * (r + 1), cy - Math.sin(rad) * (r + 1));
                divAngle -= (slices.get(i).value() / total) * totalSweep;
            }

            if (donut) {
                double hole = diameter * 0.58;
                double hx = (w - hole) / 2.0;
                double hy = y + (diameter - hole) / 2.0;
                gc.setFill(surface);
                gc.fillOval(hx, hy, hole, hole);

                gc.setStroke(ComponentSupport.themeBorder(ctx));
                gc.setLineWidth(0.75);
                gc.strokeOval(hx, hy, hole, hole);

                gc.setFill(ComponentSupport.themeForeground(ctx));
                gc.setFont(Font.font(ComponentFonts.MONO_FAMILY, FontWeight.BOLD, 18));
                gc.setTextAlign(TextAlignment.CENTER);
                double textY = semi ? (h - 24) : (h / 2.0 + 3);
                gc.fillText(ComponentSupport.formatNumber(total), w / 2.0, textY);

                gc.setFill(ComponentSupport.themeMuted(ctx));
                gc.setFont(Font.font(ComponentFonts.MONO_FAMILY, FontWeight.MEDIUM, 10));
                gc.fillText("TOTAL", w / 2.0, textY + 15);
            }
        }
    }

    // ── 40. RadialChart (Canvas — precision flat-cap arcs + 12-o'clock index) ─

    public static final class RadialChartComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(8);
            box.getStyleClass().add("openui-chart-container");
            box.setAlignment(Pos.CENTER);

            Canvas canvas = new Canvas(280, 220);
            FlowPane legend = ChartDataSupport.buildLegend(List.of(), ctx);
            VBox body = new VBox(8, canvas, legend);
            body.setAlignment(Pos.CENTER);

            StackPane empty = ChartDataSupport.buildEmptyPlaceholder(180);
            Label caption = ChartDataSupport.buildCaption(box);

            box.getChildren().addAll(body, empty, caption);
            box.getProperties().put("openui.radial.canvas", canvas);
            box.getProperties().put("openui.radial.legend", legend);
            box.getProperties().put("openui.radial.body", body);
            box.getProperties().put("openui.radial.empty", empty);
            box.getProperties().put("openui.radial.caption", caption);
            update(box, node, ctx);
            PlotterMotion.animateEntrance(box, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            Canvas canvas = (Canvas) box.getProperties().get("openui.radial.canvas");
            FlowPane legend = (FlowPane) box.getProperties().get("openui.radial.legend");
            VBox body = (VBox) box.getProperties().get("openui.radial.body");
            StackPane empty = (StackPane) box.getProperties().get("openui.radial.empty");
            Label caption = (Label) box.getProperties().get("openui.radial.caption");
            if (canvas == null || legend == null) return false;

            List<ChartDataSupport.SliceData> slices = ChartDataSupport.extract1D(node.props());
            boolean isEmpty = slices.isEmpty();
            ChartDataSupport.setEmptyState(empty, body, isEmpty, ctx);
            if (!isEmpty) {
                var inputs = new SliceInputs(slices, "radial", "", List.copyOf(ComponentSupport.palette(ctx)),
                        ComponentSupport.isDark(ctx), Locale.getDefault(Locale.Category.FORMAT));
                if (!inputs.equals(canvas.getProperties().get(SliceInputs.class))) {
                    canvas.getProperties().put(SliceInputs.class, inputs);
                    drawRadial(canvas, slices, ctx);
                    List<String> names = slices.stream()
                            .map(s -> s.category() + ": " + ComponentSupport.formatNumber(s.value()))
                            .toList();
                    ChartDataSupport.updateLegend(legend, names, ctx, false);
                }
            }
            ChartDataSupport.updateCaption(caption, box, summarize1D(slices, "RADIAL COMPLETION"));
            String desc = ChartDataSupport.describe1D("Radial chart", slices, false, ctx != null && ctx.isStreaming());
            canvas.setAccessibleRole(AccessibleRole.IMAGE_VIEW);
            AccessibilitySupport.setAccessibleText(box, desc);
            AccessibilitySupport.setAccessibleText(canvas, desc);
            return true;
        }

        private void drawRadial(Canvas canvas, List<ChartDataSupport.SliceData> slices, RenderContext ctx) {
            GraphicsContext gc = canvas.getGraphicsContext2D();
            double w = canvas.getWidth();
            double h = canvas.getHeight();
            gc.clearRect(0, 0, w, h);
            if (slices.isEmpty()) return;

            double maxVal = slices.stream().mapToDouble(ChartDataSupport.SliceData::value).max().orElse(1.0);
            if (maxVal <= 0) maxVal = 1.0;

            double cx = w / 2.0;
            double cy = h / 2.0;
            double maxRadius = Math.min(w, h) * 0.42;
            int count = Math.min(slices.size(), 6);
            double bandWidth = Math.max(9, (maxRadius * 0.72) / Math.max(1, count));
            double strokeW = Math.max(5.5, bandWidth * 0.58);

            gc.setLineCap(StrokeLineCap.BUTT);
            gc.setLineWidth(strokeW);

            Color trackColor = ComponentSupport.themeBorder(ctx);
            for (int i = 0; i < count; i++) {
                double r = maxRadius - i * bandWidth;
                if (r < 12) break;
                // Background gauge track
                gc.setStroke(trackColor.deriveColor(0, 1, 1, 0.55));
                gc.strokeArc(cx - r, cy - r, r * 2, r * 2, 90, -270, ArcType.OPEN);

                // Value arc
                double sweep = (slices.get(i).value() / maxVal) * 270.0;
                gc.setStroke(ComponentSupport.paletteColor(ctx, i));
                gc.strokeArc(cx - r, cy - r, r * 2, r * 2, 90, -sweep, ArcType.OPEN);
            }

            // Precision 0-origin hairline tick at 12 o'clock
            double innerR = Math.max(10, maxRadius - (count - 1) * bandWidth - strokeW * 0.7);
            gc.setStroke(ComponentSupport.themeMuted(ctx));
            gc.setLineWidth(1.0);
            gc.strokeLine(cx, cy - maxRadius - strokeW * 0.7, cx, cy - innerR);
        }
    }

    // ── 41. SingleStackedBarChart (Canvas — sharp 0px segments + contrast ink) ─

    public static final class SingleStackedBarChartComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(8);
            box.getStyleClass().add("openui-chart-container");

            Pane barHost = new Pane();
            barHost.setPrefHeight(30);
            barHost.setMinHeight(30);
            Canvas canvas = new Canvas(420, 30);
            barHost.getChildren().add(canvas);
            barHost.widthProperty().addListener((obs, o, n) -> {
                if (n.doubleValue() > 40) {
                    canvas.setWidth(n.doubleValue());
                    Object last = box.getProperties().get("openui.ssb.last");
                    Object lastCtx = box.getProperties().get("openui.ssb.ctx");
                    if (last instanceof List<?> l && lastCtx instanceof RenderContext rc) {
                        @SuppressWarnings("unchecked")
                        List<ChartDataSupport.SliceData> sl = (List<ChartDataSupport.SliceData>) l;
                        drawStackedBar(canvas, sl, rc);
                    }
                }
            });

            FlowPane legend = ChartDataSupport.buildLegend(List.of(), ctx);
            VBox body = new VBox(8, barHost, legend);
            StackPane empty = ChartDataSupport.buildEmptyPlaceholder(70);
            Label caption = ChartDataSupport.buildCaption(box);

            box.getChildren().addAll(body, empty, caption);
            box.getProperties().put("openui.ssb.canvas", canvas);
            box.getProperties().put("openui.ssb.legend", legend);
            box.getProperties().put("openui.ssb.body", body);
            box.getProperties().put("openui.ssb.empty", empty);
            box.getProperties().put("openui.ssb.caption", caption);
            update(box, node, ctx);
            PlotterMotion.animateEntrance(box, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            Canvas canvas = (Canvas) box.getProperties().get("openui.ssb.canvas");
            FlowPane legend = (FlowPane) box.getProperties().get("openui.ssb.legend");
            VBox body = (VBox) box.getProperties().get("openui.ssb.body");
            StackPane empty = (StackPane) box.getProperties().get("openui.ssb.empty");
            Label caption = (Label) box.getProperties().get("openui.ssb.caption");
            if (canvas == null || legend == null) return false;

            List<ChartDataSupport.SliceData> slices = ChartDataSupport.extract1D(node.props());
            double total = slices.stream().mapToDouble(ChartDataSupport.SliceData::value).sum();
            boolean isEmpty = slices.isEmpty() || total <= 0;

            box.getProperties().put("openui.ssb.last", slices);
            box.getProperties().put("openui.ssb.ctx", ctx);
            ChartDataSupport.setEmptyState(empty, body, isEmpty, ctx);
            if (!isEmpty) {
                var inputs = new SliceInputs(slices, "ssb", Double.toString(canvas.getWidth()),
                        List.copyOf(ComponentSupport.palette(ctx)), ComponentSupport.isDark(ctx),
                        Locale.getDefault(Locale.Category.FORMAT));
                if (!inputs.equals(canvas.getProperties().get(SliceInputs.class))) {
                    canvas.getProperties().put(SliceInputs.class, inputs);
                    drawStackedBar(canvas, slices, ctx);
                    List<String> names = slices.stream()
                            .map(s -> s.category() + String.format(" %.0f%%", (s.value() / total) * 100.0))
                            .toList();
                    ChartDataSupport.updateLegend(legend, names, ctx, false);
                }
            }
            ChartDataSupport.updateCaption(caption, box, summarize1D(slices, "SEGMENT ALLOCATION"));
            String desc = ChartDataSupport.describe1D("Stacked bar chart", slices, true, ctx != null && ctx.isStreaming());
            canvas.setAccessibleRole(AccessibleRole.IMAGE_VIEW);
            AccessibilitySupport.setAccessibleText(box, desc);
            AccessibilitySupport.setAccessibleText(canvas, desc);
            return true;
        }

        private void drawStackedBar(Canvas canvas, List<ChartDataSupport.SliceData> slices, RenderContext ctx) {
            GraphicsContext gc = canvas.getGraphicsContext2D();
            double w = canvas.getWidth();
            double h = canvas.getHeight();
            gc.clearRect(0, 0, w, h);

            double total = slices.stream().mapToDouble(ChartDataSupport.SliceData::value).sum();
            if (slices.isEmpty() || total <= 0) return;

            double barH = 24;
            double y = (h - barH) / 2.0;
            double x = 0;

            for (int i = 0; i < slices.size(); i++) {
                double segW = (slices.get(i).value() / total) * w;
                if (segW < 1) {
                    x += segW;
                    continue;
                }
                Color fill = ComponentSupport.paletteColor(ctx, i);
                gc.setFill(fill);
                double drawW = (i == slices.size() - 1) ? Math.max(1, w - x) : Math.max(1, segW - 1.5);
                gc.fillRect(x, y, drawW, barH);
                if (segW > 38) {
                    gc.setFill(ChartDataSupport.contrastInkFor(fill));
                    gc.setFont(Font.font(ComponentFonts.MONO_FAMILY, FontWeight.BOLD, 10.5));
                    gc.setTextAlign(TextAlignment.CENTER);
                    gc.fillText(String.format("%.0f%%", (slices.get(i).value() / total) * 100.0),
                            x + drawW / 2.0, y + 16);
                }
                x += segW;
            }
        }
    }

    // ── 42. ScatterChart ─────────────────────────────────────────────────────

    public static final class ScatterChartComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(8);
            box.getStyleClass().add("openui-chart-container");
            NumberAxis x = new NumberAxis();
            NumberAxis y = new NumberAxis();
            x.setForceZeroInRange(false);
            y.setForceZeroInRange(false);
            ScatterChart<Number, Number> chart = new ScatterChart<>(x, y);
            chart.setAnimated(false);
            chart.setPrefHeight(260);
            chart.getStyleClass().add("openui-chart");
            StackPane empty = ChartDataSupport.buildEmptyPlaceholder(180);
            Label caption = ChartDataSupport.buildCaption(box);

            box.getChildren().addAll(chart, empty, caption);
            box.getProperties().put("openui.scatter.chart", chart);
            box.getProperties().put("openui.scatter.empty", empty);
            box.getProperties().put("openui.scatter.caption", caption);
            update(box, node, ctx);
            PlotterMotion.animateEntrance(box, ctx);
            return box;
        }

        @Override
        @SuppressWarnings("unchecked")
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            ScatterChart<Number, Number> chart = (ScatterChart<Number, Number>) box.getProperties().get("openui.scatter.chart");
            StackPane empty = (StackPane) box.getProperties().get("openui.scatter.empty");
            Label caption = (Label) box.getProperties().get("openui.scatter.caption");
            if (chart == null) return false;

            String xl = ComponentSupport.strOrNull(node.props(), "xLabel");
            String yl = ComponentSupport.strOrNull(node.props(), "yLabel");
            List<ChartDataSupport.ScatterSeriesData> datasets = ChartDataSupport.extractScatter(node.props());
            boolean isEmpty = datasets.isEmpty() || datasets.stream().allMatch(ds -> ds.points().isEmpty());

            ChartDataSupport.setEmptyState(empty, chart, isEmpty, ctx);
            if (!isEmpty) {
                var inputs = new ScatterInputs(datasets, xl, yl, List.copyOf(ComponentSupport.palette(ctx)),
                        ComponentSupport.isDark(ctx));
                if (!inputs.equals(chart.getProperties().get(ScatterInputs.class))) {
                    chart.getProperties().put(ScatterInputs.class, inputs);
                    chart.getXAxis().setAnimated(false);
                    chart.getYAxis().setAnimated(false);
                    chart.getXAxis().setLabel(xl != null && !xl.isBlank() ? xl.toUpperCase(Locale.ROOT) : null);
                    chart.getYAxis().setLabel(yl != null && !yl.isBlank() ? yl.toUpperCase(Locale.ROOT) : null);

                    ObservableList<XYChart.Series<Number, Number>> fxSeriesList = FXCollections.observableArrayList();
                    for (ChartDataSupport.ScatterSeriesData ds : datasets) {
                        XYChart.Series<Number, Number> s = new XYChart.Series<>();
                        s.setName(ds.name());
                        for (ChartDataSupport.ScatterPoint pt : ds.points()) {
                            s.getData().add(new XYChart.Data<>(pt.x(), pt.y()));
                        }
                        fxSeriesList.add(s);
                    }
                    chart.setData(fxSeriesList);
                    ChartDataSupport.applySeriesColorsToChart(chart, ctx);
                }
            }
            String summary = (xl != null && yl != null) ? (yl + " VS " + xl)
                    : datasets.stream().map(ChartDataSupport.ScatterSeriesData::name).collect(Collectors.joining(" / "));
            ChartDataSupport.updateCaption(caption, box, summary.isEmpty() ? "SCATTER CORRELATION" : summary);
            String desc = ChartDataSupport.describeScatter(datasets, xl, yl, ctx != null && ctx.isStreaming());
            AccessibilitySupport.setAccessibleText(box, desc);
            AccessibilitySupport.setAccessibleText(chart, desc);
            return true;
        }
    }

    // ── Data-carrier components: Series, Slice, ScatterSeries, Point ─────────

    public static final class DataMarkerComponent implements FxComponent {
        private final String kind;

        public DataMarkerComponent(String kind) {
            this.kind = kind;
        }

        @Override
        public Node create(UINode node, RenderContext ctx) {
            Label l = new Label();
            l.setVisible(false);
            l.setManaged(false);
            AccessibilitySupport.markDecorative(l);
            l.getStyleClass().add("openui-chart-data-" + kind.toLowerCase(Locale.ROOT));
            return l;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            return existing instanceof Label;
        }
    }
}
