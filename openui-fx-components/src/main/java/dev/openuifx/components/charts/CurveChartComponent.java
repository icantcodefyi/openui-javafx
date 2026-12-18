package dev.openuifx.components.charts;

import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.charts.CartesianCharts.CurveVariant;
import dev.openuifx.components.support.ChartDataSupport;
import dev.openuifx.components.support.ChartFormat;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.PlotterMotion;
import javafx.scene.Node;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.function.BiFunction;

import static dev.openuifx.components.charts.CartesianCharts.hoverCategories;
import static dev.openuifx.components.charts.CartesianCharts.plotHeight;
import static dev.openuifx.components.charts.CartesianCharts.populateCategoryNumberChart;

/**
 * The shared body of LineChart and AreaChart, which differ only in the chart node they draw:
 * one line, or one filled area, per series across the categories.
 */
abstract class CurveChartComponent<C extends XYChart<String, Number> & CurveChartComponent.CurveChart>
        implements FxComponent {
    /** A chart node that draws its series with a {@link CurveVariant} and marks a hovered category. */
    interface CurveChart {
        void setCurveVariant(CurveVariant variant);

        /**
         * Shows the dots of one category, as react-ui does under the pointer.
         *
         * @param category the category, or null for none
         */
        void setHoveredCategory(String category);
    }


    private final String key;
    private final String kind;
    private final BiFunction<CategoryAxis, NumberAxis, C> newChart;

    /**
     * @param key      the node property prefix, such as {@code openui.line}
     * @param kind     the chart's accessible name, such as {@code Line chart}
     * @param newChart creates the chart node
     */
    CurveChartComponent(String key, String kind, BiFunction<CategoryAxis, NumberAxis, C> newChart) {
        this.key = key;
        this.kind = kind;
        this.newChart = newChart;
    }

    @Override
    public Node create(UINode node, RenderContext ctx) {
        VBox box = ChartComponents.chartBox();
        C chart = newChart.apply(new CategoryAxis(), ChartFormat.numberAxis());
        chart.setAnimated(false);
        chart.getStyleClass().add("openui-chart");
        StackPane empty = ChartDataSupport.buildEmptyPlaceholder(180);

        box.getChildren().addAll(chart, empty);
        box.getProperties().put(key + ".chart", chart);
        box.getProperties().put(key + ".empty", empty);
        update(box, node, ctx);
        PlotterMotion.animateEntrance(box, ctx);
        return box;
    }

    @Override
    @SuppressWarnings("unchecked")
    public boolean update(Node existing, UINode node, RenderContext ctx) {
        if (!(existing instanceof VBox box)) return false;
        C chart = (C) box.getProperties().get(key + ".chart");
        StackPane empty = (StackPane) box.getProperties().get(key + ".empty");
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
            CartesianCharts.fitValueAxis(chart, data);
        }
        hoverCategories(chart, (CategoryAxis) chart.getXAxis(), false, data, isEmpty, ctx, chart::setHoveredCategory);
        String desc = ChartDataSupport.describe2D(kind, data, xl, yl, ChartComponents.streaming(ctx));
        ChartComponents.describe(box, chart, desc);
        return true;
    }
}
