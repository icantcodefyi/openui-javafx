package dev.openuifx.components.charts;

import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.charts.CartesianCharts.CurveVariant;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.ChartDataSupport;
import dev.openuifx.components.support.ChartFormat;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.PlotterMotion;
import javafx.scene.Node;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import static dev.openuifx.components.charts.CartesianCharts.hoverCategories;
import static dev.openuifx.components.charts.CartesianCharts.plotHeight;
import static dev.openuifx.components.charts.CartesianCharts.populateCategoryNumberChart;

/** AreaChart: one filled area per series across the categories. */
public final class AreaChartComponent implements FxComponent {
    @Override
    public Node create(UINode node, RenderContext ctx) {
        VBox box = new VBox(8);
        box.getStyleClass().add("openui-chart-container");
        VariantAreaChart chart = new VariantAreaChart(new CategoryAxis(), ChartFormat.numberAxis());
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
