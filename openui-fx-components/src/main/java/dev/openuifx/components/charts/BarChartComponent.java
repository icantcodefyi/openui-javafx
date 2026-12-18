package dev.openuifx.components.charts;

import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ChartDataSupport;
import dev.openuifx.components.support.ChartFormat;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.PlotterMotion;
import javafx.scene.Node;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.StackedBarChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.Locale;

import static dev.openuifx.components.charts.CartesianCharts.configureBars;
import static dev.openuifx.components.charts.CartesianCharts.hoverCategories;
import static dev.openuifx.components.charts.CartesianCharts.plotHeight;
import static dev.openuifx.components.charts.CartesianCharts.populateCategoryNumberChart;
import static dev.openuifx.components.charts.CartesianCharts.swapChart;

/** BarChart: vertical bars per category, grouped or stacked by series. */
public final class BarChartComponent implements FxComponent {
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
        NumberAxis y = ChartFormat.numberAxis();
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
