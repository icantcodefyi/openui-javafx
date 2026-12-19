package dev.openuifx.components.charts;

import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ChartDataSupport;
import dev.openuifx.components.support.ChartFormat;
import dev.openuifx.components.support.ChartHover;
import dev.openuifx.components.support.ComponentFonts;
import dev.openuifx.components.support.ComponentSupport;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.chart.Axis;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.StackedBarChart;
import javafx.scene.chart.XYChart;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.IntStream;

/**
 * Cartesian 2D chart components: BarChart, LineChart, AreaChart, and HorizontalBarChart.
 * LineChart and AreaChart support {@code linear}, {@code natural} (monotone cubic spline),
 * and {@code step} (step-after) curve geometries while preserving in-place updates and memoization.
 * Each component and chart node lives in its own class in this package. This class registers the
 * components and holds the data, hover and marker helpers they share.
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

    static <X, Y> XYChart<X, Y> configureBars(XYChart<X, Y> chart, CategoryAxis categories) {
        var gap = categories.categorySpacingProperty().multiply(chart.getXAxis() == categories ? 0.36 : 0.20);
        if (chart instanceof BarChart<?, ?> bars) bars.categoryGapProperty().bind(gap);
        if (chart instanceof StackedBarChart<?, ?> bars) bars.categoryGapProperty().bind(gap);
        chart.setAnimated(false);
        chart.getStyleClass().add("openui-chart");
        return chart;
    }

    /**
     * A measured, unmanaged readout cannot impose a minimum size on a short bar. The readout shows
     * only where it fits with 4 px to spare on each side, so a bar narrower than 8 px never shows it.
     * Such a bar creates no readout until it is first that wide: a chart of hundreds of thin bars
     * then keeps one node per bar instead of two, and styles and lays out half as many.
     */
    static final class ValueBar extends StackPane {
        private final Color ink;
        private double value;
        private Text readout;

        ValueBar(double value, Color fill) {
            this.value = value;
            this.ink = ChartDataSupport.contrastInkFor(fill);
        }

        /** The readout, or null while the bar has never been wide enough to show it. */
        Text readout() { return readout; }

        void setValue(double next) {
            if (Double.compare(value, next) == 0) return;
            value = next;
            if (readout != null) {
                readout.setText(ComponentSupport.formatNumber(next));
                requestLayout();
            }
        }

        @Override protected void layoutChildren() {
            if (readout == null) {
                if (getWidth() < 8) return;
                readout = new Text(ComponentSupport.formatNumber(value));
                readout.setFont(Font.font(ComponentFonts.MONO_FAMILY, FontWeight.MEDIUM, 11));
                readout.setFill(ink);
                readout.setManaged(false);
                readout.setMouseTransparent(true);
                AccessibilitySupport.markDecorative(readout);
                getChildren().add(readout);
                readout.applyCss();
            }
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
            // The series must hold one point per present value, at the same categories.
            var points = fxSeries.getData();
            int idx = 0;
            for (int i = 0; i < categories.size() && i < nextSeries.values().size(); i++) {
                if (nextSeries.values().get(i) == null) continue;
                if (idx >= points.size() || !Objects.equals(points.get(idx).getXValue(), categories.get(i))) return false;
                idx++;
            }
            if (idx != points.size()) return false;
        }
        return true;
    }

    /**
     * Gives {@code axis} new categories. {@link CategoryAxis#setCategories} turns auto-ranging off
     * but leaves the range valid, and the axis recomputes its ticks and spacing only for a new
     * range or length. A category list streamed after the chart's width settled kept the ticks of
     * an earlier frame, so the range is invalidated too.
     */
    static void setCategories(CategoryAxis axis, List<String> categories) {
        if (!Objects.equals(new ArrayList<>(axis.getCategories()), categories)) {
            axis.setCategories(FXCollections.observableArrayList(categories));
            axis.invalidateRange(categories);
        }
    }

    /**
     * Updates a bar chart whose series are unchanged in number and name, keeping every bar while
     * its category stays at the same position. Bars after the first moved or changed category are
     * removed and created again, as a rebuild would create them, so style classes such as
     * {@code data7} come out the same. Streaming a long literal appends a few bars per frame
     * instead of creating every bar again. Returns false, having changed nothing, when only a
     * rebuild gives the same result: duplicate categories, now or in the bars on screen, where
     * {@link BarChart} keeps the first bar of a rebuilt series but replaces it when a bar is added
     * later, and keys its bars by category.
     */
    private static boolean updateBarsInPlace(BarChart<String, Number> chart, List<String> shown,
                                             List<String> categories,
                                             List<ChartDataSupport.SeriesData> series, RenderContext ctx) {
        var existing = chart.getData();
        if (existing == null || existing.size() != series.size() || series.isEmpty()) return false;
        if (!distinct(shown) || !distinct(categories)) return false;
        int[] kept = new int[series.size()];
        for (int s = 0; s < series.size(); s++) {
            var fxSeries = existing.get(s);
            var next = series.get(s);
            if (!Objects.equals(fxSeries.getName(), next.category())) return false;
            var fxData = fxSeries.getData();
            int idx = 0;
            for (int i = 0; i < categories.size() && i < next.values().size() && idx < fxData.size(); i++) {
                if (next.values().get(i) == null) continue;
                var point = fxData.get(idx);
                if (!Objects.equals(categories.get(i), point.getXValue()) || !(point.getNode() instanceof ValueBar)) break;
                idx++;
            }
            kept[s] = idx;
        }
        for (int s = 0; s < series.size(); s++) {
            var fxData = existing.get(s).getData();
            if (kept[s] < fxData.size()) fxData.remove(kept[s], fxData.size());
        }
        setCategories((CategoryAxis) chart.getXAxis(), categories);
        for (int s = 0; s < series.size(); s++) {
            var fxData = existing.get(s).getData();
            var values = series.get(s).values();
            Color fill = null;
            List<XYChart.Data<String, Number>> added = new ArrayList<>();
            int idx = 0;
            for (int i = 0; i < categories.size() && i < values.size(); i++) {
                Double v = values.get(i);
                if (v == null) continue;
                if (idx < kept[s]) {
                    var point = fxData.get(idx);
                    if (!Objects.equals(point.getYValue(), v)) point.setYValue(v);
                    ((ValueBar) point.getNode()).setValue(v);
                } else {
                    if (fill == null) fill = ComponentSupport.paletteColor(ctx, s);
                    XYChart.Data<String, Number> point = new XYChart.Data<>(categories.get(i), v);
                    point.setNode(new ValueBar(v, fill));
                    added.add(point);
                }
                idx++;
            }
            if (!added.isEmpty()) fxData.addAll(added);
        }
        return true;
    }

    private static boolean distinct(List<String> values) {
        return new HashSet<>(values).size() == values.size();
    }

    /** Labels an axis, or removes its label when {@code label} is blank, and turns off its animation. */
    static void labelAxis(Axis<?> axis, String label) {
        String next = label != null && !label.isBlank() ? label : null;
        if (!Objects.equals(axis.getLabel(), next)) axis.setLabel(next);
        axis.setAnimated(false);
    }

    /**
     * Ranges the value axis of {@code chart} over d3's nice range for {@code data}: each value, and
     * for series that share a bar, each category's total of negative values and of positive values.
     * Call it after the data or the stack groups change.
     */
    static void fitValueAxis(XYChart<?, ?> chart, ChartDataSupport.Chart2D data) {
        int seriesCount = data.series().size();
        List<List<Integer>> slots;
        if (chart instanceof StackedBarChart<?, ?>) {
            slots = List.of(IntStream.range(0, seriesCount).boxed().toList());
        } else if (chart instanceof GroupedBarChart grouped && grouped.getData().size() == seriesCount) {
            slots = grouped.slots();
        } else {
            slots = IntStream.range(0, seriesCount).mapToObj(List::of).toList();
        }
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        int categories = data.labels().size();
        for (List<Integer> slot : slots) {
            for (int i = 0; i < categories; i++) {
                double below = 0, above = 0;
                boolean any = false;
                for (int s : slot) {
                    List<Double> values = data.series().get(s).values();
                    Double v = i < values.size() ? values.get(i) : null;
                    if (v == null || !Double.isFinite(v)) continue;
                    any = true;
                    if (slot.size() == 1) {
                        below = above = v;
                    } else if (v < 0) {
                        below += v;
                    } else {
                        above += v;
                    }
                }
                if (!any) continue;
                min = Math.min(min, below);
                max = Math.max(max, above);
            }
        }
        NumberAxis axis = (NumberAxis) (chart.getYAxis() instanceof NumberAxis ? chart.getYAxis() : chart.getXAxis());
        ChartFormat.fitAxis(axis, min, max);
    }

    static void populateCategoryNumberChart(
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
        labelAxis(xAxis, xLabel);
        labelAxis(yAxis, yLabel);

        List<String> categories = data.labels();
        if (chart instanceof BarChart<String, Number> bars && prev != null && prev.dark() == dark
                && prev.palette().equals(palette) && updateBarsInPlace(bars, prev.data().labels(), categories, data.series(), ctx)) {
            // Done: only the bars past the shared prefix were replaced.
        } else if (canUpdateSeriesInPlace(chart, categories, data.series())) {
            setCategories(xAxis, categories);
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
            setCategories(xAxis, categories);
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
        return new ChartHover.Payload(ChartDataSupport.label(data.labels().get(index)), items);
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
            Set<Integer> present = new HashSet<>();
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

    static double plotHeight(UINode node, RenderContext ctx, boolean empty) {
        double height = ComponentSupport.num(node.props(), "height", 0);
        // A partial numeric argument (e.g. 1, 19, 190) must not collapse the axes.
        if (height > 0 && (!ctx.isStreaming() || height >= 100)) return height;
        // Split the difference between the 190px minimum and 260px default.
        return empty ? 225 : 260;
    }

    /** Put {@code next} where {@code chart} was in the chart's container. */
    static void swapChart(VBox box, Node chart, Node next) {
        int at = box.getChildren().indexOf(chart);
        if (at >= 0) box.getChildren().set(at, next);
        else box.getChildren().add(0, next);
    }
}
