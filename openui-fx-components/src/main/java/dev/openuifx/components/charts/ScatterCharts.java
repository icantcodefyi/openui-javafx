package dev.openuifx.components.charts;

import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.ChartDataSupport;
import dev.openuifx.components.support.ChartFormat;
import dev.openuifx.components.support.ChartHover;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.PlotterMotion;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.ScatterChart;
import javafx.scene.chart.XYChart;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Objects;

/**
 * ScatterChart component with optional {@code z} bubble sizing for {@code Point(x, y, z)}.
 */
public final class ScatterCharts {

    private ScatterCharts() {}

    public static void register(ComponentRegistry registry) {
        registry.register("ScatterChart", new ScatterChartComponent());
    }

    /**
     * react-ui's {@code calculateScatterDomain}: the data's extent padded by a tenth of its span on
     * each side, not below zero when the data is not. Upstream also clamps negative data at zero,
     * which would hide those points, so here a negative minimum keeps its padding.
     */
    static void fitPadded(NumberAxis axis, double min, double max) {
        double pad = (max - min) * 0.1;
        double low = min - pad;
        if (min >= 0) low = Math.max(0, low);
        ChartFormat.fitAxis(axis, low, max + pad);
    }

    public static final class ScatterChartComponent implements FxComponent {
        @Override
        public Node create(UINode node, RenderContext ctx) {
            VBox box = ChartComponents.chartBox();
            NumberAxis x = ChartFormat.numberAxis();
            NumberAxis y = ChartFormat.numberAxis();
            x.setForceZeroInRange(false);
            y.setForceZeroInRange(false);
            ScatterChart<Number, Number> chart = new ScatterChart<>(x, y);
            chart.setAnimated(false);
            chart.setPrefHeight(260);
            chart.getStyleClass().add("openui-chart");
            StackPane empty = ChartDataSupport.buildEmptyPlaceholder(260);

            box.getChildren().addAll(chart, empty);
            box.getProperties().put("openui.scatter.chart", chart);
            box.getProperties().put("openui.scatter.empty", empty);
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
            if (chart == null) return false;

            String xl = ComponentSupport.strOrNull(node.props(), "xLabel");
            String yl = ComponentSupport.strOrNull(node.props(), "yLabel");
            List<ChartDataSupport.ScatterSeriesData> datasets = ChartDataSupport.extractScatter(node.props());
            boolean isEmpty = datasets.isEmpty() || datasets.stream().allMatch(ds -> ds.points().isEmpty());

            ChartDataSupport.setEmptyState(empty, chart, isEmpty, ctx);
            if (!isEmpty) {
                var inputs = new ChartComponents.ScatterInputs(datasets, xl, yl,
                        List.copyOf(ComponentSupport.palette(ctx)),
                        ComponentSupport.isDark(ctx));
                if (!inputs.equals(chart.getProperties().get(ChartComponents.ScatterInputs.class))) {
                    chart.getProperties().put(ChartComponents.ScatterInputs.class, inputs);
                    chart.getXAxis().setAnimated(false);
                    chart.getYAxis().setAnimated(false);
                    chart.getXAxis().setLabel(xl != null && !xl.isBlank() ? xl : null);
                    chart.getYAxis().setLabel(yl != null && !yl.isBlank() ? yl : null);

                    var points = datasets.stream().flatMap(ds -> ds.points().stream()).toList();
                    var zs = points.stream().map(ChartDataSupport.ScatterPoint::z).filter(Objects::nonNull)
                            .mapToDouble(Double::doubleValue).summaryStatistics();
                    double minZ = zs.getMin();
                    double maxZ = zs.getMax();
                    boolean hasZ = Double.isFinite(minZ) && Double.isFinite(maxZ);

                    ObservableList<XYChart.Series<Number, Number>> fxSeriesList = FXCollections.observableArrayList();
                    for (ChartDataSupport.ScatterSeriesData ds : datasets) {
                        XYChart.Series<Number, Number> s = new XYChart.Series<>();
                        s.setName(ds.name());
                        for (ChartDataSupport.ScatterPoint pt : ds.points()) {
                            XYChart.Data<Number, Number> dataPoint = new XYChart.Data<>(pt.x(), pt.y());
                            if (hasZ && pt.z() != null) {
                                // The chart creates the point's symbol once the point is added.
                                double scale = computeZScale(pt.z(), minZ, maxZ);
                                dataPoint.nodeProperty().addListener((obs, oldN, newN) -> {
                                    if (newN != null) {
                                        newN.setScaleX(scale);
                                        newN.setScaleY(scale);
                                    }
                                });
                            }
                            s.getData().add(dataPoint);
                        }
                        fxSeriesList.add(s);
                    }
                    chart.setData(fxSeriesList);
                    var xs = points.stream().mapToDouble(ChartDataSupport.ScatterPoint::x).summaryStatistics();
                    var ys = points.stream().mapToDouble(ChartDataSupport.ScatterPoint::y).summaryStatistics();
                    fitPadded((NumberAxis) chart.getXAxis(), xs.getMin(), xs.getMax());
                    fitPadded((NumberAxis) chart.getYAxis(), ys.getMin(), ys.getMax());
                    ChartDataSupport.applySeriesColorsToChart(chart, ctx);
                }
            }
            ChartComponents.hover(chart, ctx, isEmpty, (sceneX, sceneY) ->
                    nearestPoint(chart, datasets, xl, yl, sceneX, sceneY, ctx));
            String desc = ChartDataSupport.describeScatter(datasets, xl, yl, ChartComponents.streaming(ctx));
            ChartComponents.describe(box, chart, desc);
            return true;
        }

        /** react-ui snaps to the nearest point within 30 pixels. */
        static final double SNAP_RADIUS = 30;

        static ChartHover.Payload nearestPoint(ScatterChart<Number, Number> chart,
                                               List<ChartDataSupport.ScatterSeriesData> datasets,
                                               String xLabel, String yLabel,
                                               double sceneX, double sceneY, RenderContext ctx) {
            Node plot = chart.lookup(".chart-plot-background");
            if (plot == null) return null;
            Point2D inPlot = plot.sceneToLocal(sceneX, sceneY);
            if (inPlot == null || !plot.getLayoutBounds().contains(inPlot)) return null;
            Point2D onX = chart.getXAxis().sceneToLocal(sceneX, sceneY);
            Point2D onY = chart.getYAxis().sceneToLocal(sceneX, sceneY);
            double best = Double.POSITIVE_INFINITY;
            int bestSeries = -1;
            ChartDataSupport.ScatterPoint hit = null;
            for (int si = 0; si < datasets.size(); si++) {
                for (ChartDataSupport.ScatterPoint pt : datasets.get(si).points()) {
                    double dx = chart.getXAxis().getDisplayPosition(pt.x()) - onX.getX();
                    double dy = chart.getYAxis().getDisplayPosition(pt.y()) - onY.getY();
                    double distance = Math.sqrt(dx * dx + dy * dy);
                    if (distance < best) {
                        best = distance;
                        bestSeries = si;
                        hit = pt;
                    }
                }
            }
            if (hit == null || best > SNAP_RADIUS) return null;
            var color = ComponentSupport.paletteColor(ctx, bestSeries);
            return new ChartHover.Payload(datasets.get(bestSeries).name(), List.of(
                    new ChartHover.Item(xLabel != null ? xLabel : "X", ChartFormat.tooltip(hit.x()), color),
                    new ChartHover.Item(yLabel != null ? yLabel : "Y", ChartFormat.tooltip(hit.y()), color)));
        }

        private static double computeZScale(double z, double minZ, double maxZ) {
            if (maxZ <= minZ) return 1.25;
            double frac = (z - minZ) / (maxZ - minZ);
            return 0.8 + Math.sqrt(Math.max(0.0, Math.min(1.0, frac))) * 1.4;
        }
    }
}
