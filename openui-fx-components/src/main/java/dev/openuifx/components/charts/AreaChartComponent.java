package dev.openuifx.components.charts;

/** AreaChart: one filled area per series across the categories. */
public final class AreaChartComponent extends CurveChartComponent<VariantAreaChart> {
    public AreaChartComponent() {
        super("openui.area", "Area chart", (x, y) -> {
            VariantAreaChart chart = new VariantAreaChart(x, y);
            chart.setCreateSymbols(true);
            return chart;
        });
    }
}
