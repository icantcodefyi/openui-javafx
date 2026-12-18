package dev.openuifx.components.charts;

import dev.openuifx.components.charts.CartesianCharts.CurveVariant;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.shape.Path;

import java.util.Objects;

import static dev.openuifx.components.charts.CartesianCharts.applyMarkers;
import static dev.openuifx.components.charts.CurveGeometry.applyRuns;
import static dev.openuifx.components.charts.CurveGeometry.displayedRuns;

/** A JavaFX line chart that draws its series with a {@link CartesianCharts.CurveVariant}. */
public final class VariantLineChart extends LineChart<String, Number> {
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
