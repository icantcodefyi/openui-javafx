package dev.openuifx.components.charts;

import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ChartDataSupport;
import dev.openuifx.components.support.ChartFormat;
import dev.openuifx.components.support.ChartHover;
import dev.openuifx.components.support.ComponentFonts;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.PlotterMotion;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Point2D;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.chart.AreaChart;
import javafx.scene.chart.Axis;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.StackedBarChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.ClosePath;
import javafx.scene.shape.CubicCurveTo;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;
import javafx.scene.shape.PathElement;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Cartesian 2D chart components: BarChart, LineChart, AreaChart, and HorizontalBarChart.
 * LineChart and AreaChart support {@code linear}, {@code natural} (monotone cubic spline),
 * and {@code step} (step-after) curve geometries while preserving in-place updates and memoization.
 */
public final class CartesianCharts {

    private CartesianCharts() {}

    public static void register(ComponentRegistry registry) {
        registry.register("BarChart", new BarChartComponent());
        registry.register("LineChart", new LineChartComponent());
        registry.register("AreaChart", new AreaChartComponent());
        registry.register("HorizontalBarChart", new HorizontalBarChartComponent());
    }

    public enum CurveVariant {
        LINEAR,
        NATURAL,
        STEP;

        public static CurveVariant parse(String raw) {
            if (raw == null || raw.isBlank()) return LINEAR;
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "natural" -> NATURAL;
                case "step" -> STEP;
                default -> LINEAR;
            };
        }
    }

    // ── Shared helpers ───────────────────────────────────────────────────────

    private static <X, Y> XYChart<X, Y> configureBars(XYChart<X, Y> chart, CategoryAxis categories) {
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
            String variant,
            String xLabel,
            String yLabel,
            double height,
            RenderContext ctx
    ) {
        var prev = (ChartComponents.ChartInputs) chart.getProperties().get(ChartComponents.ChartInputs.class);
        var palette = List.copyOf(ComponentSupport.palette(ctx));
        boolean dark = ComponentSupport.isDark(ctx);
        var inputs = new ChartComponents.ChartInputs(data, variant, xLabel, yLabel, height, palette,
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
        ChartFormat.installAxisFormat(yAxis);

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
        chart.getProperties().put(ChartComponents.ChartInputs.class, inputs);
    }

    // ── Curve geometry helpers for LineChart and AreaChart ───────────────────

    /**
     * The displayed points of a series, split into runs of adjacent categories. A category the
     * series has no value for ends a run, so the line breaks there instead of bridging the gap
     * or dropping to zero, as upstream does for a missing value.
     */
    static List<List<double[]>> displayedRuns(
            XYChart.Series<String, Number> series,
            Axis<String> xAxis,
            Axis<Number> yAxis
    ) {
        Map<String, Integer> order = new HashMap<>();
        if (xAxis instanceof CategoryAxis categories) {
            for (String c : categories.getCategories()) order.putIfAbsent(c, order.size());
        }
        List<List<double[]>> runs = new ArrayList<>();
        List<double[]> run = null;
        int previous = Integer.MIN_VALUE;
        for (XYChart.Data<String, Number> d : series.getData()) {
            if (d.getXValue() == null || d.getYValue() == null) continue;
            double x = xAxis.getDisplayPosition(d.getXValue());
            double y = yAxis.getDisplayPosition(d.getYValue());
            if (!Double.isFinite(x) || !Double.isFinite(y)) continue;
            int index = order.getOrDefault(d.getXValue(), previous + 1);
            if (run == null || index != previous + 1) {
                run = new ArrayList<>();
                runs.add(run);
            }
            run.add(new double[]{x, y});
            previous = index;
        }
        return runs;
    }

    /** Draws each run as its own piece of the path. */
    static void applyRuns(ObservableList<PathElement> elements, List<List<double[]>> runs,
                          CurveVariant variant, boolean fill, double baseY) {
        List<PathElement> out = new ArrayList<>();
        for (List<double[]> run : runs) {
            ObservableList<PathElement> piece = FXCollections.observableArrayList();
            applyCurveElements(piece, run, variant, fill, baseY);
            out.addAll(piece);
        }
        elements.setAll(out);
    }

    /**
     * Rewrites {@code elements} with {@link CurveVariant#LINEAR}, {@link CurveVariant#STEP}
     * (step-after), or {@link CurveVariant#NATURAL} (Fritsch-Carlson monotone cubic spline)
     * path elements. When {@code fill} is true, closes the path along {@code baseY}.
     */
    static void applyCurveElements(
            ObservableList<PathElement> elements,
            List<double[]> pts,
            CurveVariant variant,
            boolean fill,
            double baseY
    ) {
        elements.clear();
        int n = pts.size();
        if (n == 0) return;

        double x0 = pts.get(0)[0];
        double y0 = pts.get(0)[1];
        if (n == 1) {
            if (!fill) elements.add(new MoveTo(x0, y0));
            return;
        }

        if (fill) {
            elements.add(new MoveTo(x0, baseY));
            elements.add(new LineTo(x0, y0));
        } else {
            elements.add(new MoveTo(x0, y0));
        }

        switch (variant) {
            case STEP -> {
                for (int i = 1; i < n; i++) {
                    double prevY = pts.get(i - 1)[1];
                    double curX = pts.get(i)[0];
                    double curY = pts.get(i)[1];
                    elements.add(new LineTo(curX, prevY));
                    elements.add(new LineTo(curX, curY));
                }
            }
            case NATURAL -> {
                double[] xs = new double[n];
                double[] ys = new double[n];
                for (int i = 0; i < n; i++) {
                    xs[i] = pts.get(i)[0];
                    ys[i] = pts.get(i)[1];
                }
                double[] dx = new double[n - 1];
                double[] m = new double[n - 1];
                for (int i = 0; i < n - 1; i++) {
                    dx[i] = xs[i + 1] - xs[i];
                    m[i] = Math.abs(dx[i]) < 1e-9 ? 0.0 : (ys[i + 1] - ys[i]) / dx[i];
                }
                double[] t = new double[n];
                t[0] = m[0];
                t[n - 1] = m[n - 2];
                for (int i = 1; i < n - 1; i++) {
                    if (m[i - 1] * m[i] <= 0.0) {
                        t[i] = 0.0;
                    } else {
                        double w1 = 2.0 * dx[i] + dx[i - 1];
                        double w2 = dx[i] + 2.0 * dx[i - 1];
                        t[i] = (w1 + w2) / (w1 / m[i - 1] + w2 / m[i]);
                    }
                }
                for (int i = 0; i < n - 1; i++) {
                    if (Math.abs(m[i]) < 1e-9) {
                        t[i] = 0.0;
                        t[i + 1] = 0.0;
                    } else {
                        double alpha = t[i] / m[i];
                        double beta = t[i + 1] / m[i];
                        double magSq = alpha * alpha + beta * beta;
                        if (magSq > 9.0) {
                            double tau = 3.0 / Math.sqrt(magSq);
                            t[i] = tau * alpha * m[i];
                            t[i + 1] = tau * beta * m[i];
                        }
                    }
                }
                for (int i = 0; i < n - 1; i++) {
                    double thirdDx = dx[i] / 3.0;
                    double cp1x = xs[i] + thirdDx;
                    double cp1y = ys[i] + t[i] * thirdDx;
                    double cp2x = xs[i + 1] - thirdDx;
                    double cp2y = ys[i + 1] - t[i + 1] * thirdDx;
                    elements.add(new CubicCurveTo(cp1x, cp1y, cp2x, cp2y, xs[i + 1], ys[i + 1]));
                }
            }
            case LINEAR -> {
                for (int i = 1; i < n; i++) {
                    elements.add(new LineTo(pts.get(i)[0], pts.get(i)[1]));
                }
            }
        }

        if (fill) {
            elements.add(new LineTo(pts.get(n - 1)[0], baseY));
            elements.add(new ClosePath());
        }
    }

    public static final class VariantLineChart extends LineChart<String, Number> {
        private CurveVariant variant = CurveVariant.LINEAR;
        private String hovered;

        /**
         * Shows the dots of one category, as react-ui does under the pointer.
         *
         * @param category the category, or null for none
         */
        public void setHoveredCategory(String category) {
            if (Objects.equals(hovered, category)) return;
            hovered = category;
            applyMarkers(this, hovered);
        }

        public VariantLineChart(CategoryAxis xAxis, NumberAxis yAxis) {
            super(xAxis, yAxis);
        }

        public CurveVariant getCurveVariant() { return variant; }

        public void setCurveVariant(CurveVariant next) {
            CurveVariant resolved = next == null ? CurveVariant.LINEAR : next;
            if (this.variant != resolved) {
                this.variant = resolved;
                requestChartLayout();
            }
        }

        @Override
        protected void layoutPlotChildren() {
            super.layoutPlotChildren();
            applyMarkers(this, hovered);
            for (Series<String, Number> series : getData()) {
                if (!(series.getNode() instanceof Path linePath)) continue;
                var runs = displayedRuns(series, getXAxis(), getYAxis());
                // JavaFX already draws an unbroken linear line.
                if (variant == CurveVariant.LINEAR && runs.size() <= 1) continue;
                applyRuns(linePath.getElements(), runs, variant, false, 0.0);
            }
        }
    }

    public static final class VariantAreaChart extends AreaChart<String, Number> {
        private CurveVariant variant = CurveVariant.LINEAR;
        private String hovered;

        /**
         * Shows the dots of one category, as react-ui does under the pointer.
         *
         * @param category the category, or null for none
         */
        public void setHoveredCategory(String category) {
            if (Objects.equals(hovered, category)) return;
            hovered = category;
            applyMarkers(this, hovered);
        }

        public VariantAreaChart(CategoryAxis xAxis, NumberAxis yAxis) {
            super(xAxis, yAxis);
        }

        public CurveVariant getCurveVariant() { return variant; }

        public void setCurveVariant(CurveVariant next) {
            CurveVariant resolved = next == null ? CurveVariant.LINEAR : next;
            if (this.variant != resolved) {
                this.variant = resolved;
                requestChartLayout();
            }
        }

        @Override
        protected void layoutPlotChildren() {
            super.layoutPlotChildren();
            applyMarkers(this, hovered);
            double zeroPos = getYAxis().getZeroPosition();
            double axisHeight = getYAxis().getHeight();
            double baseY = Double.isNaN(zeroPos) ? axisHeight : Math.max(0.0, Math.min(axisHeight, zeroPos));
            for (Series<String, Number> series : getData()) {
                if (!(series.getNode() instanceof Group group)) continue;
                Path fillPath = null;
                Path linePath = null;
                for (Node child : group.getChildren()) {
                    if (child instanceof Path p) {
                        if (p.getStyleClass().contains("chart-series-area-fill")) fillPath = p;
                        else if (p.getStyleClass().contains("chart-series-area-line")) linePath = p;
                    }
                }
                var runs = displayedRuns(series, getXAxis(), getYAxis());
                if (variant == CurveVariant.LINEAR && runs.size() <= 1) continue;
                if (linePath != null) applyRuns(linePath.getElements(), runs, variant, false, baseY);
                if (fillPath != null) applyRuns(fillPath.getElements(), runs, variant, true, baseY);
            }
        }
    }

    // ── Hover ────────────────────────────────────────────────────────────────

    /**
     * Installs react-ui's category hover: the pointer anywhere over the plot picks the nearest
     * category, and the tooltip lists every series at it, with {@code No data} for a missing value.
     *
     * @param mark told the hovered category, or null when the pointer leaves
     */
    static void hoverCategories(XYChart<?, ?> chart, CategoryAxis axis, boolean horizontal,
                                ChartDataSupport.Chart2D data, boolean empty, RenderContext ctx,
                                Consumer<String> mark) {
        if (empty) {
            ChartHover.install(chart, ctx, null);
            return;
        }
        ChartHover.install(chart, ctx, (sceneX, sceneY) -> {
            String category = Double.isNaN(sceneX) ? null : nearestCategory(chart, axis, horizontal, sceneX, sceneY);
            if (mark != null) mark.accept(category);
            return category == null ? null : categoryPayload(data, data.labels().indexOf(category), ctx);
        });
    }

    static ChartHover.Payload categoryPayload(ChartDataSupport.Chart2D data, int index, RenderContext ctx) {
        if (index < 0) return null;
        List<ChartHover.Item> items = new ArrayList<>();
        for (int s = 0; s < data.series().size(); s++) {
            var series = data.series().get(s);
            Double value = index < series.values().size() ? series.values().get(index) : null;
            items.add(new ChartHover.Item(series.category(),
                    value == null ? ChartDataSupport.MISSING_VALUE_LABEL : ChartFormat.tooltip(value),
                    ComponentSupport.paletteColor(ctx, s)));
        }
        return new ChartHover.Payload(data.labels().get(index), items);
    }

    /** The category nearest the pointer along its axis, or null outside the plot area. */
    static String nearestCategory(XYChart<?, ?> chart, CategoryAxis axis, boolean horizontal,
                                  double sceneX, double sceneY) {
        Node plot = chart.lookup(".chart-plot-background");
        if (plot == null) return null;
        Point2D inPlot = plot.sceneToLocal(sceneX, sceneY);
        if (inPlot == null || !plot.getLayoutBounds().contains(inPlot)) return null;
        Point2D onAxis = axis.sceneToLocal(sceneX, sceneY);
        if (onAxis == null) return null;
        double at = horizontal ? onAxis.getY() : onAxis.getX();
        String nearest = null;
        double best = Double.POSITIVE_INFINITY;
        for (String category : axis.getCategories()) {
            double distance = Math.abs(axis.getDisplayPosition(category) - at);
            if (distance < best) {
                best = distance;
                nearest = category;
            }
        }
        return nearest;
    }

    /**
     * react-ui draws no dots on a line or area by default. A point with no neighbour, which has no
     * line of its own, keeps its dot, and the hovered category shows a dot on every series.
     */
    static void applyMarkers(XYChart<String, Number> chart, String hovered) {
        Map<String, Integer> order = new HashMap<>();
        if (chart.getXAxis() instanceof CategoryAxis categories) {
            for (String c : categories.getCategories()) order.putIfAbsent(c, order.size());
        }
        for (XYChart.Series<String, Number> series : chart.getData()) {
            java.util.Set<Integer> present = new java.util.HashSet<>();
            for (XYChart.Data<String, Number> d : series.getData()) {
                if (d.getYValue() != null && order.containsKey(d.getXValue())) present.add(order.get(d.getXValue()));
            }
            for (XYChart.Data<String, Number> d : series.getData()) {
                Node symbol = d.getNode();
                if (symbol == null) continue;
                Integer i = order.get(d.getXValue());
                boolean lone = i != null && !present.contains(i - 1) && !present.contains(i + 1);
                boolean show = lone || (hovered != null && hovered.equals(d.getXValue()));
                if (symbol.isVisible() != show) symbol.setVisible(show);
            }
        }
    }

    private static double plotHeight(UINode node, RenderContext ctx, boolean empty) {
        double height = ComponentSupport.num(node.props(), "height", 0);
        // A partial numeric argument (e.g. 1, 19, 190) must not collapse the axes.
        if (height > 0 && (!ctx.isStreaming() || height >= 100)) return height;
        // Split the difference between the 190px minimum and 260px default.
        return empty ? 225 : 260;
    }

    // ── BarChart ─────────────────────────────────────────────────────────────

    public static final class BarChartComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(8);
            box.getStyleClass().add("openui-chart-container");
            String variant = ComponentSupport.str(node.props(), "variant", "grouped");
            XYChart<String, Number> chart = buildBarChart(variant);
            StackPane empty = ChartDataSupport.buildEmptyPlaceholder(180);
            Label caption = ChartDataSupport.buildCaption();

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
                    : new GroupedBarChart(x, y);
            return configureBars(chart, x);
        }

        @Override
        @SuppressWarnings("unchecked")
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            String variant = ComponentSupport.str(node.props(), "variant", "grouped").toLowerCase(Locale.ROOT);
            XYChart<String, Number> chart = (XYChart<String, Number>) box.getProperties().get("openui.bar.chart");
            if (chart == null) return false;
            if ("stacked".equals(variant) != (chart instanceof StackedBarChart<?, ?>)) {
                // JavaFX has separate grouped and stacked bar charts; swap the chart, keep the node.
                XYChart<String, Number> next = buildBarChart(variant);
                swapChart(box, chart, next);
                box.getProperties().put("openui.bar.chart", next);
                chart = next;
            }
            // Upstream reads stackGroups only in grouped mode; a stacked chart already shares one bar.
            if (chart instanceof GroupedBarChart grouped) grouped.setStackGroups(node.props().map("stackGroups"));
            StackPane empty = (StackPane) box.getProperties().get("openui.bar.empty");
            Label caption = (Label) box.getProperties().get("openui.bar.caption");

            ChartDataSupport.Chart2D data = ChartDataSupport.extract2D(node.props());
            String xl = ComponentSupport.strOrNull(node.props(), "xLabel");
            String yl = ComponentSupport.strOrNull(node.props(), "yLabel");
            boolean isEmpty = !data.hasSamples();

            double plotHeight = plotHeight(node, ctx, isEmpty);
            empty.setPrefHeight(plotHeight);
            ChartDataSupport.setEmptyState(empty, chart, isEmpty, ctx);
            if (!isEmpty) {
                populateCategoryNumberChart(chart, data, variant, xl, yl, plotHeight, ctx);
            }
            hoverCategories(chart, (CategoryAxis) chart.getXAxis(), false, data, isEmpty, ctx, null);
            ChartDataSupport.updateCaption(caption, ctx, ChartComponents.summarize2D(data, xl, yl, "BAR PLOT"));
            String desc = ChartDataSupport.describe2D(
                    "stacked".equals(variant) ? "Stacked bar chart" : "Bar chart",
                    data, xl, yl, ctx != null && ctx.isStreaming());
            AccessibilitySupport.setAccessibleText(box, desc);
            AccessibilitySupport.setAccessibleText(chart, desc);
            return true;
        }
    }

    /**
     * A grouped bar chart whose series can share a bar, as upstream's {@code stackGroups} does.
     * Series with the same stack ID stack in one slot, in series order, positive values upward
     * and negative values downward from zero. A series without an ID keeps a slot of its own.
     * Without shared IDs the chart lays out exactly as {@link BarChart}.
     */
    public static final class GroupedBarChart extends BarChart<String, Number> {
        private Map<String, Object> stackGroups = Map.of();

        public GroupedBarChart(CategoryAxis xAxis, NumberAxis yAxis) {
            super(xAxis, yAxis);
        }

        public Map<String, Object> getStackGroups() { return stackGroups; }

        /** Series name to stack ID. A null map clears the groups. */
        public void setStackGroups(Map<String, Object> groups) {
            Map<String, Object> next = groups == null || groups.isEmpty() ? Map.of() : new LinkedHashMap<>(groups);
            if (next.equals(stackGroups)) return;
            stackGroups = next;
            updateAxisRange();
            requestChartLayout();
        }

        /** Series indices per bar slot. Slots keep the order of their first series. */
        public List<List<Integer>> slots() {
            List<List<Integer>> slots = new ArrayList<>();
            Map<Object, List<Integer>> byId = new HashMap<>();
            for (int i = 0; i < getData().size(); i++) {
                String name = getData().get(i).getName();
                List<Integer> slot = null;
                boolean grouped = name != null && stackGroups.containsKey(name);
                if (grouped) slot = byId.get(stackGroups.get(name));
                if (slot == null) {
                    slot = new ArrayList<>();
                    slots.add(slot);
                    if (grouped) byId.put(stackGroups.get(name), slot);
                }
                slot.add(i);
            }
            return slots;
        }

        private List<Map<String, Data<String, Number>>> pointsByCategory() {
            List<Map<String, Data<String, Number>>> out = new ArrayList<>(getData().size());
            for (Series<String, Number> series : getData()) {
                Map<String, Data<String, Number>> points = new HashMap<>();
                for (Data<String, Number> d : series.getData()) points.putIfAbsent(d.getXValue(), d);
                out.add(points);
            }
            return out;
        }

        private static double value(Data<String, Number> point) {
            Number v = point == null ? null : point.getYValue();
            return v == null || !Double.isFinite(v.doubleValue()) ? 0 : v.doubleValue();
        }

        @Override
        protected void updateAxisRange() {
            super.updateAxisRange();
            var slots = slots();
            if (slots.size() == getData().size() || !getYAxis().isAutoRanging()) return;
            var points = pointsByCategory();
            List<Number> extents = new ArrayList<>();
            for (String category : ((CategoryAxis) getXAxis()).getCategories()) {
                for (List<Integer> slot : slots) {
                    double positive = 0, negative = 0;
                    for (int series : slot) {
                        double v = value(points.get(series).get(category));
                        if (v >= 0) positive += v;
                        else negative += v;
                    }
                    extents.add(positive);
                    extents.add(negative);
                }
            }
            getYAxis().invalidateRange(extents);
        }

        @Override
        protected void layoutPlotChildren() {
            var slots = slots();
            if (slots.size() == getData().size()) {
                super.layoutPlotChildren();
                return;
            }
            CategoryAxis xAxis = (CategoryAxis) getXAxis();
            NumberAxis yAxis = (NumberAxis) getYAxis();
            // The same band arithmetic as BarChart, with one band per slot instead of per series.
            double space = xAxis.getCategorySpacing();
            double barWidth = (space - (getCategoryGap() + getBarGap())) / slots.size() - getBarGap();
            if (barWidth <= 0) barWidth = 1;
            double offset = -((space - getCategoryGap()) / 2);
            var points = pointsByCategory();
            for (String category : xAxis.getCategories()) {
                double center = xAxis.getDisplayPosition(category);
                if (Double.isNaN(center)) continue;
                for (int s = 0; s < slots.size(); s++) {
                    double left = center + offset + (barWidth + getBarGap()) * s;
                    double positive = 0, negative = 0;
                    for (int series : slots.get(s)) {
                        Data<String, Number> point = points.get(series).get(category);
                        if (point == null || point.getNode() == null) continue;
                        double v = value(point);
                        double from = v >= 0 ? positive : negative;
                        double to = from + v;
                        if (v >= 0) positive = to;
                        else negative = to;
                        double a = yAxis.getDisplayPosition(from);
                        double b = yAxis.getDisplayPosition(to);
                        point.getNode().resizeRelocate(left, Math.min(a, b), barWidth, Math.abs(a - b));
                    }
                }
            }
        }
    }

    // ── LineChart ────────────────────────────────────────────────────────────

    public static final class LineChartComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(8);
            box.getStyleClass().add("openui-chart-container");
            VariantLineChart chart = new VariantLineChart(new CategoryAxis(), new NumberAxis());
            chart.setAnimated(false);
            chart.setCreateSymbols(true);
            chart.getStyleClass().add("openui-chart");
            StackPane empty = ChartDataSupport.buildEmptyPlaceholder(180);
            Label caption = ChartDataSupport.buildCaption();

            box.getChildren().addAll(chart, empty, caption);
            box.getProperties().put("openui.line.chart", chart);
            box.getProperties().put("openui.line.empty", empty);
            box.getProperties().put("openui.line.caption", caption);
            update(box, node, ctx);
            PlotterMotion.animateEntrance(box, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            VariantLineChart chart = (VariantLineChart) box.getProperties().get("openui.line.chart");
            StackPane empty = (StackPane) box.getProperties().get("openui.line.empty");
            Label caption = (Label) box.getProperties().get("openui.line.caption");
            if (chart == null) return false;

            CurveVariant variant = CurveVariant.parse(ComponentSupport.str(node.props(), "variant", "linear"));
            chart.setCurveVariant(variant);

            ChartDataSupport.Chart2D data = ChartDataSupport.extract2D(node.props());
            String xl = ComponentSupport.strOrNull(node.props(), "xLabel");
            String yl = ComponentSupport.strOrNull(node.props(), "yLabel");
            boolean isEmpty = !data.hasSamples();

            double plotHeight = plotHeight(node, ctx, isEmpty);
            empty.setPrefHeight(plotHeight);
            ChartDataSupport.setEmptyState(empty, chart, isEmpty, ctx);
            if (!isEmpty) {
                populateCategoryNumberChart(chart, data, variant.name(), xl, yl, plotHeight, ctx);
            }
            hoverCategories(chart, (CategoryAxis) chart.getXAxis(), false, data, isEmpty, ctx, chart::setHoveredCategory);
            ChartDataSupport.updateCaption(caption, ctx, ChartComponents.summarize2D(data, xl, yl, "LINE TRACE"));
            String desc = ChartDataSupport.describe2D(
                    "Line chart", data, xl, yl, ctx != null && ctx.isStreaming());
            AccessibilitySupport.setAccessibleText(box, desc);
            AccessibilitySupport.setAccessibleText(chart, desc);
            return true;
        }
    }

    // ── AreaChart ────────────────────────────────────────────────────────────

    public static final class AreaChartComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(8);
            box.getStyleClass().add("openui-chart-container");
            VariantAreaChart chart = new VariantAreaChart(new CategoryAxis(), new NumberAxis());
            chart.setAnimated(false);
            chart.setCreateSymbols(true);
            chart.getStyleClass().add("openui-chart");
            StackPane empty = ChartDataSupport.buildEmptyPlaceholder(180);
            Label caption = ChartDataSupport.buildCaption();

            box.getChildren().addAll(chart, empty, caption);
            box.getProperties().put("openui.area.chart", chart);
            box.getProperties().put("openui.area.empty", empty);
            box.getProperties().put("openui.area.caption", caption);
            update(box, node, ctx);
            PlotterMotion.animateEntrance(box, ctx);
            return box;
        }

        @Override
        public boolean update(Node existing, UINode node, RenderContext ctx) {
            if (!(existing instanceof VBox box)) return false;
            VariantAreaChart chart = (VariantAreaChart) box.getProperties().get("openui.area.chart");
            StackPane empty = (StackPane) box.getProperties().get("openui.area.empty");
            Label caption = (Label) box.getProperties().get("openui.area.caption");
            if (chart == null) return false;

            CurveVariant variant = CurveVariant.parse(ComponentSupport.str(node.props(), "variant", "linear"));
            chart.setCurveVariant(variant);

            ChartDataSupport.Chart2D data = ChartDataSupport.extract2D(node.props());
            String xl = ComponentSupport.strOrNull(node.props(), "xLabel");
            String yl = ComponentSupport.strOrNull(node.props(), "yLabel");
            boolean isEmpty = !data.hasSamples();

            double plotHeight = plotHeight(node, ctx, isEmpty);
            empty.setPrefHeight(plotHeight);
            ChartDataSupport.setEmptyState(empty, chart, isEmpty, ctx);
            if (!isEmpty) {
                populateCategoryNumberChart(chart, data, variant.name(), xl, yl, plotHeight, ctx);
            }
            hoverCategories(chart, (CategoryAxis) chart.getXAxis(), false, data, isEmpty, ctx, chart::setHoveredCategory);
            ChartDataSupport.updateCaption(caption, ctx, ChartComponents.summarize2D(data, xl, yl, "AREA DISTRIBUTION"));
            String desc = ChartDataSupport.describe2D(
                    "Area chart", data, xl, yl, ctx != null && ctx.isStreaming());
            AccessibilitySupport.setAccessibleText(box, desc);
            AccessibilitySupport.setAccessibleText(chart, desc);
            return true;
        }
    }

    /** Put {@code next} where {@code chart} was in the chart's container. */
    private static void swapChart(VBox box, Node chart, Node next) {
        int at = box.getChildren().indexOf(chart);
        if (at >= 0) box.getChildren().set(at, next);
        else box.getChildren().add(0, next);
    }

    // ── HorizontalBarChart ───────────────────────────────────────────────────

    public static final class HorizontalBarChartComponent implements FxComponent {
        private static XYChart<Number, String> buildChart(String variant) {
            NumberAxis xAxis = new NumberAxis();
            ChartFormat.installAxisFormat(xAxis);
            CategoryAxis yAxis = new CategoryAxis();
            XYChart<Number, String> chart = "stacked".equalsIgnoreCase(variant)
                    ? new StackedBarChart<>(xAxis, yAxis)
                    : new BarChart<>(xAxis, yAxis);
            configureBars(chart, yAxis);
            return chart;
        }

        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = new VBox(8);
            box.getStyleClass().add("openui-chart-container");
            XYChart<Number, String> chart = buildChart(ComponentSupport.str(node.props(), "variant", "grouped"));
            StackPane empty = ChartDataSupport.buildEmptyPlaceholder(180);
            Label caption = ChartDataSupport.buildCaption();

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
            if (chart == null) return false;
            if ("stacked".equals(variant) != (chart instanceof StackedBarChart<?, ?>)) {
                XYChart<Number, String> next = buildChart(variant);
                swapChart(box, chart, next);
                box.getProperties().put("openui.hbar.chart", next);
                chart = next;
            }
            StackPane empty = (StackPane) box.getProperties().get("openui.hbar.empty");
            Label caption = (Label) box.getProperties().get("openui.hbar.caption");

            ChartDataSupport.Chart2D data = ChartDataSupport.extract2D(node.props());
            String xl = ComponentSupport.strOrNull(node.props(), "xLabel");
            String yl = ComponentSupport.strOrNull(node.props(), "yLabel");
            boolean isEmpty = !data.hasSamples();

            ChartDataSupport.setEmptyState(empty, chart, isEmpty, ctx);
            if (!isEmpty) {
                var inputs = new ChartComponents.ChartInputs(data, variant, xl, yl, 0,
                        List.copyOf(ComponentSupport.palette(ctx)),
                        ComponentSupport.isDark(ctx), Locale.getDefault(Locale.Category.FORMAT));
                if (!inputs.equals(chart.getProperties().get(ChartComponents.ChartInputs.class))) {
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
                    chart.getProperties().put(ChartComponents.ChartInputs.class, inputs);
                }
            }
            hoverCategories(chart, (CategoryAxis) chart.getYAxis(), true, data, isEmpty, ctx, null);
            ChartDataSupport.updateCaption(caption, ctx, ChartComponents.summarize2D(data, yl, xl, "HORIZONTAL BAR"));
            String desc = ChartDataSupport.describe2D(
                    "stacked".equals(variant) ? "Horizontal stacked bar chart" : "Horizontal bar chart",
                    data, yl, xl, ctx != null && ctx.isStreaming());
            AccessibilitySupport.setAccessibleText(box, desc);
            AccessibilitySupport.setAccessibleText(chart, desc);
            return true;
        }
    }
}
