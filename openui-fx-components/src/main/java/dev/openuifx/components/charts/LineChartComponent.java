package dev.openuifx.components.charts;

/** LineChart: one line per series across the categories. */
public final class LineChartComponent extends CurveChartComponent<VariantLineChart> {
    public LineChartComponent() {
        super("openui.line", "Line chart", (x, y) -> {
            VariantLineChart chart = new VariantLineChart(x, y);
            chart.setCreateSymbols(true);
            return chart;
        });
    }
}
