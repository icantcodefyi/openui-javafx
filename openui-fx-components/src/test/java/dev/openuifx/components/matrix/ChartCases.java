package dev.openuifx.components.matrix;

import dev.openuifx.components.charts.CartesianCharts;
import dev.openuifx.components.charts.GroupedBarChart;
import dev.openuifx.components.charts.VariantAreaChart;
import dev.openuifx.components.charts.VariantLineChart;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.chart.Axis;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.PieChart;
import javafx.scene.chart.StackedBarChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;

import java.util.ArrayList;
import java.util.List;

import static dev.openuifx.components.matrix.Checks.*;
import static dev.openuifx.components.matrix.Matrix.q;
import static org.junit.jupiter.api.Assertions.*;

/** Every chart, plus the Series, Slice, ScatterSeries and Point data markers they read. */
final class ChartCases {
    private ChartCases() {}

    static final String LABELS = "[\"Q1\", \"Q2\"]";
    static final String SERIES = "[Series(\"Sales\", [10, 20])]";

    @SuppressWarnings("unchecked")
    static <X, Y> XYChart<X, Y> xy(Node n, String key) {
        return (XYChart<X, Y>) n.getProperties().get(key);
    }

    static List<String> categories(Axis<?> axis) {
        return new ArrayList<>(((CategoryAxis) axis).getCategories());
    }

    static List<String> seriesNames(XYChart<?, ?> chart) {
        return chart.getData().stream().map(XYChart.Series::getName).toList();
    }

    static List<Number> yValues(XYChart<?, ?> chart, int series) {
        return chart.getData().get(series).getData().stream().map(d -> (Number) d.getYValue()).toList();
    }

    static List<String> legend(Node n, String key) {
        FlowPane legend = (FlowPane) n.getProperties().get(key);
        return Rig.styled(legend, "openui-chart-legend-label").stream().map(l -> ((Label) l).getText()).toList();
    }

    /** BarChart, LineChart and AreaChart share one signature and one set of checks. */
    private static Matrix.Fixture categoryChart(String name, String key, String type) {
        var f = new Matrix.Fixture(name, false).arg("labels", LABELS).arg("series", SERIES);
        f.prop("labels")
                .is(LABELS, (n, r) -> {
                    XYChart<String, Number> c = xy(n, key);
                    assertEquals(List.of("Q1", "Q2"), categories(c.getXAxis()));
                    accessibleText(n, type + ", 1 series: Sales (Q1 10, Q2 20)");
                })
                .is("[\"Jan\", \"Feb\"]", (n, r) -> {
                    XYChart<String, Number> c = xy(n, key);
                    assertEquals(List.of("Jan", "Feb"), categories(c.getXAxis()));
                    accessibleText(n, type + ", 1 series: Sales (Jan 10, Feb 20)");
                });
        f.prop("series")
                .is(SERIES, (n, r) -> {
                    XYChart<String, Number> c = xy(n, key);
                    assertEquals(List.of("Sales"), seriesNames(c));
                    assertEquals(List.of(10.0, 20.0), yValues(c, 0));
                })
                .is("[Series(\"Sales\", [5, null]), Series(\"Costs\", [3, 4])]", (n, r) -> {
                    XYChart<String, Number> c = xy(n, key);
                    assertEquals(List.of("Sales", "Costs"), seriesNames(c));
                    assertEquals(List.of(5.0), yValues(c, 0), "a null value is a gap");
                    assertTrue(c.isLegendVisible());
                })
                .is("empty", "[]", (n, r) -> {
                    shown(Rig.styledOne(n, "openui-chart-empty"), true);
                    accessibleText(n, type + ", no data");
                });
        f.prop("xLabel")
                .is(q("Quarter"), (n, r) -> {
                    XYChart<String, Number> c = xy(n, key);
                    assertEquals("Quarter", c.getXAxis().getLabel());
                    accessibleContains(n, "(Quarter)");
                })
                .is("null", (n, r) -> assertNull(((XYChart<?, ?>) xy(n, key)).getXAxis().getLabel()));
        f.prop("yLabel")
                .is(q("Revenue"), (n, r) -> {
                    XYChart<String, Number> c = xy(n, key);
                    assertEquals("Revenue", c.getYAxis().getLabel());
                    accessibleContains(n, "(Revenue)");
                })
                .is("null", (n, r) -> assertNull(((XYChart<?, ?>) xy(n, key)).getYAxis().getLabel()));
        f.prop("height")
                .is("320", (n, r) -> assertEquals(320, ((XYChart<?, ?>) xy(n, key)).getPrefHeight()))
                .is("default", "null", (n, r) -> assertEquals(260, ((XYChart<?, ?>) xy(n, key)).getPrefHeight()));
        return f;
    }

    static List<Matrix.Fixture> fixtures() {
        var bar = categoryChart("BarChart", "openui.bar.chart", "Bar chart");
        bar.enums("variant", v -> (n, r) -> {
            XYChart<String, Number> c = xy(n, "openui.bar.chart");
            assertEquals(v.equals("stacked"), c instanceof StackedBarChart<?, ?>);
            assertEquals(List.of("Q1", "Q2"), categories(c.getXAxis()));
            assertEquals(List.of(10.0, 20.0), yValues(c, 0));
            accessibleContains(n, v.equals("stacked") ? "Stacked bar chart" : "Bar chart");
            assertTrue(n instanceof javafx.scene.layout.VBox box && box.getChildren().contains(c));
        });
        bar.prop("stackGroups")
                .with("series", "[Series(\"Desktop\", [11, 4]), Series(\"Android\", [10, 5]), Series(\"iOS\", [9, 6])]")
                .is("{Android: \"mobile\", iOS: \"mobile\"}", (n, r) -> {
                    var c = (GroupedBarChart) n.getProperties().get("openui.bar.chart");
                    assertEquals(List.of(List.of(0), List.of(1, 2)), c.slots());
                    assertEquals(List.of(11.0, 4.0), yValues(c, 0));
                })
                .is("default", "null", (n, r) -> {
                    var c = (GroupedBarChart) n.getProperties().get("openui.bar.chart");
                    assertEquals(3, c.slots().size());
                });

        var line = categoryChart("LineChart", "openui.line.chart", "Line chart");
        line.enums("variant", v -> (n, r) -> {
            VariantLineChart c = (VariantLineChart) n.getProperties().get("openui.line.chart");
            assertEquals(CartesianCharts.CurveVariant.parse(v), c.getCurveVariant());
            assertEquals(v, c.getCurveVariant().name().toLowerCase(java.util.Locale.ROOT));
        });

        var area = categoryChart("AreaChart", "openui.area.chart", "Area chart");
        area.enums("variant", v -> (n, r) -> {
            VariantAreaChart c = (VariantAreaChart) n.getProperties().get("openui.area.chart");
            assertEquals(v, c.getCurveVariant().name().toLowerCase(java.util.Locale.ROOT));
        });

        var radar = new Matrix.Fixture("RadarChart", false).arg("labels", "[\"Speed\", \"Range\", \"Cost\"]")
                .arg("series", "[Series(\"A\", [3, 4, 5])]");
        radar.prop("labels")
                .is("[\"Speed\", \"Range\", \"Cost\"]", (n, r) -> {
                    accessibleText(n, "Radar chart, 1 series: A (Speed 3, Range 4, Cost 5)");
                    Canvas canvas = (Canvas) n.getProperties().get("openui.radar.canvas");
                    assertEquals(javafx.scene.AccessibleRole.IMAGE_VIEW, canvas.getAccessibleRole());
                })
                .is("[\"Up\", \"Down\", \"Side\"]", (n, r) -> accessibleText(n, "Radar chart, 1 series: A (Up 3, Down 4, Side 5)"));
        radar.prop("series")
                .is("[Series(\"A\", [3, 4, 5])]", (n, r) -> assertEquals(List.of("A"), legend(n, "openui.radar.legend")))
                .is("[Series(\"A\", [3, 4, 5]), Series(\"B\", [1, 2, 3])]",
                        (n, r) -> assertEquals(List.of("A", "B"), legend(n, "openui.radar.legend")))
                .is("empty", "[]", (n, r) -> accessibleText(n, "Radar chart, no data"));

        var hbar = new Matrix.Fixture("HorizontalBarChart", false).arg("labels", LABELS).arg("series", SERIES);
        hbar.prop("labels")
                .is(LABELS, (n, r) -> {
                    XYChart<Number, String> c = xy(n, "openui.hbar.chart");
                    assertEquals(List.of("Q1", "Q2"), categories(c.getYAxis()));
                    accessibleText(n, "Horizontal bar chart, 1 series: Sales (Q1 10, Q2 20)");
                })
                .is("[\"A\", \"B\", \"C\"]", (n, r) -> {
                    XYChart<Number, String> c = xy(n, "openui.hbar.chart");
                    assertEquals(List.of("A", "B", "C"), categories(c.getYAxis()));
                });
        hbar.prop("series")
                .is(SERIES, (n, r) -> assertEquals(List.of("Sales"), seriesNames(xy(n, "openui.hbar.chart"))))
                .is("[Series(\"Sales\", [1, 2]), Series(\"Costs\", [3, 4])]",
                        (n, r) -> assertEquals(List.of("Sales", "Costs"), seriesNames(xy(n, "openui.hbar.chart"))))
                .is("empty", "[]", (n, r) -> shown(Rig.styledOne(n, "openui-chart-empty"), true));
        hbar.enums("variant", v -> (n, r) -> {
            XYChart<Number, String> c = xy(n, "openui.hbar.chart");
            assertEquals(v.equals("stacked"), c instanceof StackedBarChart<?, ?>);
            assertEquals(List.of("Sales"), seriesNames(c));
        });
        hbar.prop("xLabel")
                .is(q("Units"), (n, r) -> assertEquals("Units", ((XYChart<?, ?>) xy(n, "openui.hbar.chart")).getXAxis().getLabel()))
                .is("null", (n, r) -> assertNull(((XYChart<?, ?>) xy(n, "openui.hbar.chart")).getXAxis().getLabel()));
        hbar.prop("yLabel")
                .is(q("Region"), (n, r) -> {
                    assertEquals("Region", ((XYChart<?, ?>) xy(n, "openui.hbar.chart")).getYAxis().getLabel());
                    accessibleContains(n, "(Region)");
                })
                .is("null", (n, r) -> assertNull(((XYChart<?, ?>) xy(n, "openui.hbar.chart")).getYAxis().getLabel()));

        var series = new Matrix.Fixture("Series", false).arg("category", q("Sales")).arg("values", "[10, 20]")
                .wrap(call -> "BarChart(" + LABELS + ", [" + call + "])");
        series.prop("category")
                .is(q("Sales"), (n, r) -> assertEquals(List.of("Sales"), seriesNames(xy(n, "openui.bar.chart"))))
                .is(q("Costs"), (n, r) -> accessibleContains(n, "Costs (Q1 10, Q2 20)"));
        series.prop("values")
                .is("[10, 20]", (n, r) -> assertEquals(List.of(10.0, 20.0), yValues(xy(n, "openui.bar.chart"), 0)))
                .is("[7, null]", (n, r) -> assertEquals(List.of(7.0), yValues(xy(n, "openui.bar.chart"), 0)))
                .is("[1.5, 2]", (n, r) -> accessibleContains(n, "Q1 1.50, Q2 2"));

        var pie = new Matrix.Fixture("PieChart", false).arg("labels", "[\"Rent\", \"Food\"]").arg("values", "[3, 1]");
        pie.prop("labels")
                .is("[\"Rent\", \"Food\"]", (n, r) -> {
                    PieChart c = (PieChart) n.getProperties().get("openui.pie.fxchart");
                    assertEquals(List.of("Rent", "Food"), c.getData().stream().map(PieChart.Data::getName).toList());
                    accessibleText(n, "Pie chart, 2 items: Rent 75%, Food 25%");
                })
                .is("[\"Home\", \"Eat\"]", (n, r) -> accessibleText(n, "Pie chart, 2 items: Home 75%, Eat 25%"));
        pie.prop("values")
                .is("[3, 1]", (n, r) -> {
                    PieChart c = (PieChart) n.getProperties().get("openui.pie.fxchart");
                    assertEquals(List.of(3.0, 1.0), c.getData().stream().map(PieChart.Data::getPieValue).toList());
                })
                .is("[1, 1]", (n, r) -> accessibleText(n, "Pie chart, 2 items: Rent 50%, Food 50%"))
                .is("all zero", "[0, 0]", (n, r) -> {
                    shown(Rig.styledOne(n, "openui-chart-empty"), true);
                    accessibleText(n, "Pie chart, no data");
                });
        pie.enums("variant", v -> (n, r) -> {
            boolean donut = v.equals("donut");
            assertEquals(!donut, n.getProperties().get("openui.pie.native"));
            accessibleContains(n, donut ? "Donut chart" : "Pie chart");
            if (donut) {
                assertEquals(List.of("Rent (75%)", "Food (25%)"), legend(n, "openui.pie.legend"));
                assertEquals(220, ((Canvas) n.getProperties().get("openui.pie.canvas")).getHeight());
            }
        });
        pie.enums("appearance", v -> (n, r) -> {
            boolean semi = v.equals("semiCircular");
            assertEquals(!semi, n.getProperties().get("openui.pie.native"));
            if (semi) {
                Canvas canvas = (Canvas) n.getProperties().get("openui.pie.canvas");
                assertEquals(175, canvas.getHeight());
                assertEquals(javafx.scene.AccessibleRole.IMAGE_VIEW, canvas.getAccessibleRole());
            }
        });

        var radial = new Matrix.Fixture("RadialChart", false).arg("labels", "[\"Done\", \"Left\"]").arg("values", "[6, 4]");
        radial.prop("labels")
                .is("[\"Done\", \"Left\"]", (n, r) -> {
                    accessibleText(n, "Radial chart, 2 items: Done 6, Left 4");
                    assertEquals(2, legend(n, "openui.radial.legend").size());
                })
                .is("[\"Yes\", \"No\"]", (n, r) -> accessibleText(n, "Radial chart, 2 items: Yes 6, No 4"));
        radial.prop("values")
                .is("[6, 4]", (n, r) -> accessibleContains(n, "Done 6"))
                .is("[1, 9]", (n, r) -> accessibleText(n, "Radial chart, 2 items: Done 1, Left 9"))
                .is("empty", "[]", (n, r) -> accessibleText(n, "Radial chart, no data"));

        var ssb = new Matrix.Fixture("SingleStackedBarChart", false).arg("labels", "[\"Done\", \"Left\"]").arg("values", "[3, 1]");
        ssb.prop("labels")
                .is("[\"Done\", \"Left\"]", (n, r) -> {
                    accessibleText(n, "Stacked bar chart, 2 items: Done 75%, Left 25%");
                    assertEquals(2, legend(n, "openui.ssb.legend").size());
                })
                .is("[\"A\", \"B\"]", (n, r) -> accessibleText(n, "Stacked bar chart, 2 items: A 75%, B 25%"));
        ssb.prop("values")
                .is("[3, 1]", (n, r) -> accessibleContains(n, "Done 75%"))
                .is("[1, 3]", (n, r) -> accessibleText(n, "Stacked bar chart, 2 items: Done 25%, Left 75%"));

        // Upstream Slice renders null, and a Slice inside PieChart's string labels is pruned by
        // validation, so a hidden marker that keeps its props validated is the whole behaviour.
        var slice = new Matrix.Fixture("Slice", false).arg("category", q("Rent")).arg("value", "3");
        slice.prop("category")
                .note("renders nothing, as upstream")
                .is(q("Rent"), (n, r) -> marker(n, "slice"))
                .is(q("Home"), (n, r) -> marker(n, "slice"));
        slice.prop("value")
                .note("renders nothing, as upstream")
                .is("3", (n, r) -> marker(n, "slice"))
                .is("0.5", (n, r) -> marker(n, "slice"));

        var scatter = new Matrix.Fixture("ScatterChart", false)
                .arg("datasets", "[ScatterSeries(\"A\", [Point(1, 2), Point(3, 4)])]");
        scatter.prop("datasets")
                .is("[ScatterSeries(\"A\", [Point(1, 2), Point(3, 4)])]", (n, r) -> {
                    XYChart<Number, Number> c = xy(n, "openui.scatter.chart");
                    assertEquals(List.of("A"), seriesNames(c));
                    assertEquals(2, c.getData().get(0).getData().size());
                    accessibleText(n, "Scatter chart, 1 series: A (2 points)");
                })
                .is("[ScatterSeries(\"A\", [Point(1, 2)]), ScatterSeries(\"B\", [Point(5, 6)])]",
                        (n, r) -> assertEquals(List.of("A", "B"), seriesNames(xy(n, "openui.scatter.chart"))))
                .is("empty", "[]", (n, r) -> accessibleText(n, "Scatter chart, no data"));
        scatter.prop("xLabel")
                .is(q("Height"), (n, r) -> assertEquals("Height", ((XYChart<?, ?>) xy(n, "openui.scatter.chart")).getXAxis().getLabel()))
                .is("null", (n, r) -> assertNull(((XYChart<?, ?>) xy(n, "openui.scatter.chart")).getXAxis().getLabel()));
        scatter.prop("yLabel")
                .is(q("Weight"), (n, r) -> {
                    assertEquals("Weight", ((XYChart<?, ?>) xy(n, "openui.scatter.chart")).getYAxis().getLabel());
                    accessibleContains(n, "(Weight)");
                })
                .is("null", (n, r) -> assertNull(((XYChart<?, ?>) xy(n, "openui.scatter.chart")).getYAxis().getLabel()));

        var scatterSeries = new Matrix.Fixture("ScatterSeries", false).arg("name", q("A")).arg("points", "[Point(1, 2)]")
                .wrap(call -> "ScatterChart([" + call + "])");
        scatterSeries.prop("name")
                .is(q("A"), (n, r) -> assertEquals(List.of("A"), seriesNames(xy(n, "openui.scatter.chart"))))
                .is(q("Bees"), (n, r) -> accessibleText(n, "Scatter chart, 1 series: Bees (1 point)"));
        scatterSeries.prop("points")
                .is("[Point(1, 2)]", (n, r) -> assertEquals(1, ((XYChart<?, ?>) xy(n, "openui.scatter.chart")).getData().get(0).getData().size()))
                .is("[Point(1, 2), Point(2, 3), Point(4, 1)]",
                        (n, r) -> accessibleText(n, "Scatter chart, 1 series: A (3 points)"));

        var point = new Matrix.Fixture("Point", false).arg("x", "1").arg("y", "2")
                .wrap(call -> "ScatterChart([ScatterSeries(\"A\", [" + call + ", Point(5, 6, 1)])])");
        point.prop("x")
                .is("1", (n, r) -> assertEquals(1.0, pointAt(n, 0).getXValue()))
                .is("3.5", (n, r) -> assertEquals(3.5, pointAt(n, 0).getXValue()));
        point.prop("y")
                .is("2", (n, r) -> assertEquals(2.0, pointAt(n, 0).getYValue()))
                .is("-4", (n, r) -> assertEquals(-4.0, pointAt(n, 0).getYValue()));
        point.prop("z")
                .is("bubble size", "9", (n, r) -> {
                    Node dot = pointAt(n, 0).getNode();
                    Node other = pointAt(n, 1).getNode();
                    assertNotNull(dot);
                    assertTrue(dot.getScaleX() > other.getScaleX(), "a larger z draws a larger point");
                })
                .is("none", "null", (n, r) -> assertEquals(1.0, pointAt(n, 0).getNode().getScaleX()));

        return List.of(bar, line, area, radar, hbar, series, pie, radial, ssb, slice, scatter, scatterSeries, point);
    }

    /** Data markers mount as hidden, unmanaged nodes that screen readers skip. */
    static void marker(Node n, String kind) {
        hasClass(n, "openui-chart-data-" + kind);
        assertFalse(n.isVisible());
        assertFalse(n.isManaged());
    }

    @SuppressWarnings("unchecked")
    private static XYChart.Data<Number, Number> pointAt(Node n, int i) {
        XYChart<Number, Number> c = xy(n, "openui.scatter.chart");
        return c.getData().get(0).getData().get(i);
    }
}
