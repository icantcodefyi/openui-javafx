package dev.openuifx.components.charts;

import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ChartDataSupport;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.PlotterMotion;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.Node;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.ScatterChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * ScatterChart component with optional {@code z} bubble sizing for {@code Point(x, y, z)}.
 */
public final class ScatterCharts {

    private ScatterCharts() {}

    public static void register(ComponentRegistry registry) {
        registry.register("ScatterChart", new ScatterChartComponent());
    }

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
                var inputs = new ChartComponents.ScatterInputs(datasets, xl, yl,
                        List.copyOf(ComponentSupport.palette(ctx)),
                        ComponentSupport.isDark(ctx));
                if (!inputs.equals(chart.getProperties().get(ChartComponents.ScatterInputs.class))) {
                    chart.getProperties().put(ChartComponents.ScatterInputs.class, inputs);
                    chart.getXAxis().setAnimated(false);
                    chart.getYAxis().setAnimated(false);
                    chart.getXAxis().setLabel(xl != null && !xl.isBlank() ? xl.toUpperCase(Locale.ROOT) : null);
                    chart.getYAxis().setLabel(yl != null && !yl.isBlank() ? yl.toUpperCase(Locale.ROOT) : null);

                    double minZ = Double.POSITIVE_INFINITY;
                    double maxZ = Double.NEGATIVE_INFINITY;
                    for (ChartDataSupport.ScatterSeriesData ds : datasets) {
                        for (ChartDataSupport.ScatterPoint pt : ds.points()) {
                            if (pt.z() != null) {
                                minZ = Math.min(minZ, pt.z());
                                maxZ = Math.max(maxZ, pt.z());
                            }
                        }
                    }
                    boolean hasZ = Double.isFinite(minZ) && Double.isFinite(maxZ);

                    ObservableList<XYChart.Series<Number, Number>> fxSeriesList = FXCollections.observableArrayList();
                    for (ChartDataSupport.ScatterSeriesData ds : datasets) {
                        XYChart.Series<Number, Number> s = new XYChart.Series<>();
                        s.setName(ds.name());
                        for (ChartDataSupport.ScatterPoint pt : ds.points()) {
                            XYChart.Data<Number, Number> dataPoint = new XYChart.Data<>(pt.x(), pt.y());
                            if (hasZ && pt.z() != null) {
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
                    // Apply scale to any nodes created synchronously during setData
                    if (hasZ) {
                        for (int si = 0; si < datasets.size() && si < chart.getData().size(); si++) {
                            var pts = datasets.get(si).points();
                            var fxPts = chart.getData().get(si).getData();
                            for (int pi = 0; pi < pts.size() && pi < fxPts.size(); pi++) {
                                Double z = pts.get(pi).z();
                                Node ptNode = fxPts.get(pi).getNode();
                                if (z != null && ptNode != null) {
                                    double scale = computeZScale(z, minZ, maxZ);
                                    ptNode.setScaleX(scale);
                                    ptNode.setScaleY(scale);
                                }
                            }
                        }
                    }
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

        private static double computeZScale(double z, double minZ, double maxZ) {
            if (maxZ <= minZ) return 1.25;
            double frac = (z - minZ) / (maxZ - minZ);
            return 0.8 + Math.sqrt(Math.max(0.0, Math.min(1.0, frac))) * 1.4;
        }
    }
}
