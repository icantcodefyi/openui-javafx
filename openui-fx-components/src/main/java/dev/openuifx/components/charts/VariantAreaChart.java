package dev.openuifx.components.charts;

import dev.openuifx.components.charts.CartesianCharts.CurveVariant;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.chart.AreaChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.NumberAxis;
import javafx.scene.shape.Path;

import java.util.Objects;

import static dev.openuifx.components.charts.CartesianCharts.applyMarkers;
import static dev.openuifx.components.charts.CurveGeometry.applyRuns;
import static dev.openuifx.components.charts.CurveGeometry.displayedRuns;

/** A JavaFX area chart that draws its series with a {@link CartesianCharts.CurveVariant}. */
public final class VariantAreaChart extends AreaChart<String, Number> {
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
