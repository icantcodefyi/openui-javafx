package dev.openuifx.components.charts;

import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.charts.CartesianCharts.ValueBar;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ChartDataSupport;
import dev.openuifx.components.support.ChartFormat;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.PlotterMotion;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.Node;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.StackedBarChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import static dev.openuifx.components.charts.CartesianCharts.configureBars;
import static dev.openuifx.components.charts.CartesianCharts.hoverCategories;
import static dev.openuifx.components.charts.CartesianCharts.swapChart;

/** HorizontalBarChart: horizontal bars per category, grouped or stacked by series. */
public final class HorizontalBarChartComponent implements FxComponent {
    private static XYChart<Number, String> buildChart(String variant) {
        NumberAxis xAxis = ChartFormat.numberAxis();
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
                xAxis.setLabel(xl != null && !xl.isBlank() ? xl : null);
                yAxis.setLabel(yl != null && !yl.isBlank() ? yl : null);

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
