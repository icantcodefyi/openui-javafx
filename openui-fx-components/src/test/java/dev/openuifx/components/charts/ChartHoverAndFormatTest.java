package dev.openuifx.components.charts;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import dev.openuifx.components.support.ChartFormat;
import dev.openuifx.components.support.ChartHover;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.PieChart;
import javafx.scene.chart.ScatterChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static dev.openuifx.components.testdouble.FxTestSupport.runOnFxAndWait;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Chart hover tooltips, axis labels and line dots as react-ui 0.20.6 draws them: {@code ChartTooltip}
 * and {@code useTooltipPayload}, {@code numberTickFormatter}, {@code createAxisTickFormatter},
 * {@code tooltipNumberFormatter}, and LineSeries' lone-point dots.
 */
class ChartHoverAndFormatTest {

    // ── Formats, ported from styleUtils.test.ts ──────────────────────────────

    @Test
    void numberTickFormatterAbbreviatesLargeValues() {
        assertEquals("0", ChartFormat.abbreviate(0));
        assertEquals("950", ChartFormat.abbreviate(950));
        assertEquals("1.0K", ChartFormat.abbreviate(1000));
        assertEquals("9.5K", ChartFormat.abbreviate(9500));
        assertEquals("12K", ChartFormat.abbreviate(12000));
        assertEquals("1.0M", ChartFormat.abbreviate(1_000_000));
        assertEquals("1.2M", ChartFormat.abbreviate(1_200_000));
        assertEquals("2.5B", ChartFormat.abbreviate(2_500_000_000.0));
        assertEquals("3.0T", ChartFormat.abbreviate(3e12));
        assertEquals("-12K", ChartFormat.abbreviate(-12000));
        assertEquals("47.38", ChartFormat.abbreviate(47.38));
    }

    @Test
    void axisLabelsTakeTheirPrecisionFromTheTickSpacing() {
        assertEquals(List.of("0", "0.005", "0.010", "0.015", "0.020"), axis(0, 0.005, 0.01, 0.015, 0.02));
        assertEquals(List.of("-0.5", "0", "0.5", "1.0"), axis(-0.5, 0, 0.5, 1));
        assertEquals(List.of("0.3", "0.2", "0.1"), axis(0.3, 0.2, 0.1));
        assertEquals(List.of("5", "10", "15", "20"), axis(5, 10, 15, 20));
        assertEquals(List.of("2.0K", "4.0K", "6.0K", "8.0K", "10K"), axis(2000, 4000, 6000, 8000, 10000));
        assertEquals(List.of("0.13"), axis(0.125));
    }

    @Test
    void javaFxSpacingsThatD3NeverPicksKeepTheirDecimals() {
        assertEquals(1, ChartFormat.fxAxisPrecision(0, 2.5), "7.5 must not round to 8");
        assertEquals("7.5", ChartFormat.axisLabel(7.5, ChartFormat.fxAxisPrecision(0, 2.5)));
        assertEquals("5.0", ChartFormat.axisLabel(5, ChartFormat.fxAxisPrecision(0, 2.5)));
        assertEquals(2, ChartFormat.fxAxisPrecision(0, 0.25));
        assertEquals(0, ChartFormat.fxAxisPrecision(0, 5), "a d3 spacing is unchanged");
        assertEquals(3, ChartFormat.fxAxisPrecision(0, 0.005), "a d3 spacing is unchanged");
        assertEquals(0, ChartFormat.fxAxisPrecision(0, 2500));
    }

    private static List<String> axis(double... ticks) {
        int precision = ticks.length < 2 ? -1 : ChartFormat.axisPrecision(ticks[0], ticks[1]);
        List<String> out = new ArrayList<>();
        for (double t : ticks) out.add(ChartFormat.axisLabel(t, precision));
        return out;
    }

    @Test
    void tooltipValuesGroupThenScale() {
        assertEquals("1,234.568", ChartFormat.tooltip(1234.5678));
        assertEquals("99,999", ChartFormat.tooltip(99999));
        assertEquals("0.5", ChartFormat.tooltip(0.5));
        assertEquals("123.4K", ChartFormat.tooltip(123456));
        assertEquals("1.9M", ChartFormat.tooltip(1_999_999));
        assertEquals("-250K", ChartFormat.tooltip(-250000));
        assertEquals("42.5%", ChartFormat.percent(42.5, 100));
        assertEquals("0%", ChartFormat.percent(1, 0));
    }

    // ── Rendered charts ──────────────────────────────────────────────────────

    private static OpenUIView render(String program) {
        OpenUIView view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        Scene scene = new Scene(view, 640, 480);
        scene.getStylesheets().add(StandardComponents.stylesheetUrl());
        view.setText(program);
        view.flush();
        view.applyCss();
        view.layout();
        return view;
    }

    @SuppressWarnings("unchecked")
    private static <X, Y> XYChart<X, Y> chart(Parent view) {
        return (XYChart<X, Y>) view.lookup(".openui-chart");
    }

    /** The scene point over a category, halfway down the plot. */
    private static Point2D overCategory(XYChart<?, ?> chart, CategoryAxis axis, String category, boolean horizontal) {
        Node plot = chart.lookup(".chart-plot-background");
        Point2D middle = plot.localToScene(plot.getLayoutBounds().getCenterX(), plot.getLayoutBounds().getCenterY());
        double at = axis.getDisplayPosition(category);
        Point2D onAxis = horizontal ? axis.localToScene(0, at) : axis.localToScene(at, 0);
        return horizontal ? new Point2D(middle.getX(), onAxis.getY()) : new Point2D(onAxis.getX(), middle.getY());
    }

    @Test
    void lineChartListsEverySeriesAtTheHoveredCategory() {
        runOnFxAndWait(() -> {
            OpenUIView view = render("""
                    root = LineChart(["Mon", "Tue", "Wed"], [Series("Visits", [1200, null, 1500]), Series("Signups", [40, 52, 61])])
                    """);
            XYChart<String, Number> chart = chart(view);
            Point2D tue = overCategory(chart, (CategoryAxis) chart.getXAxis(), "Tue", false);
            ChartHover.Payload payload = ChartHover.hover(chart, tue.getX(), tue.getY());
            assertNotNull(payload);
            assertEquals("Tue", payload.label());
            assertEquals(List.of("Visits", "Signups"), payload.items().stream().map(ChartHover.Item::name).toList());
            assertEquals(List.of("No data", "52"), payload.items().stream().map(ChartHover.Item::value).toList());

            Point2D mon = overCategory(chart, (CategoryAxis) chart.getXAxis(), "Mon", false);
            assertEquals("1,200", ChartHover.hover(chart, mon.getX(), mon.getY()).items().get(0).value());
            assertNull(ChartHover.hover(chart, 1, 1), "outside the plot area there is no tooltip");
            assertNull(ChartHover.current(chart));
        });
    }

    @Test
    void lineDotsShowOnlyForLonePointsAndTheHoveredCategory() {
        runOnFxAndWait(() -> {
            OpenUIView view = render("""
                    root = LineChart(["A", "B", "C", "D", "E"], [Series("S", [1, 2, null, 4, null])])
                    """);
            var chart = (CartesianCharts.VariantLineChart) view.lookup(".openui-chart");
            assertEquals(List.of(false, false, true), visibleDots(chart), "only D, between two gaps, has a dot");

            Point2D b = overCategory(chart, (CategoryAxis) chart.getXAxis(), "B", false);
            ChartHover.hover(chart, b.getX(), b.getY());
            assertEquals(List.of(false, true, true), visibleDots(chart), "the hovered category shows its dot");
            ChartHover.clear(chart);
            assertEquals(List.of(false, false, true), visibleDots(chart), "leaving the chart hides it again");
        });
    }

    @Test
    void areaChartFollowsTheSameDotRule() {
        runOnFxAndWait(() -> {
            OpenUIView view = render("""
                    root = AreaChart(["A", "B", "C"], [Series("S", [1, 2, 3])])
                    """);
            assertEquals(List.of(false, false, false), visibleDots(chart(view)));
        });
    }

    private static List<Boolean> visibleDots(XYChart<String, Number> chart) {
        return chart.getData().get(0).getData().stream().map(d -> d.getNode().isVisible()).toList();
    }

    @Test
    void largeValueAxesAreAbbreviated() {
        runOnFxAndWait(() -> {
            OpenUIView view = render("""
                    root = BarChart(["Q1", "Q2"], [Series("Revenue", [12000, 48000])])
                    """);
            XYChart<String, Number> chart = chart(view);
            NumberAxis y = (NumberAxis) chart.getYAxis();
            List<String> labels = y.getTickMarks().stream().map(t -> y.getTickLabelFormatter().toString(t.getValue())).toList();
            assertTrue(labels.contains("10K") || labels.contains("20K"), "labels: " + labels);
            assertTrue(labels.stream().noneMatch(l -> l.contains(",") || l.length() > 4), "labels: " + labels);

            Point2D q2 = overCategory(chart, (CategoryAxis) chart.getXAxis(), "Q2", false);
            assertEquals("48,000", ChartHover.hover(chart, q2.getX(), q2.getY()).items().get(0).value());
        });
    }

    @Test
    void axisWidensWhenItsSpacingNeedsDecimals() {
        runOnFxAndWait(() -> {
            OpenUIView view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            StackPane root = new StackPane(view);
            Scene scene = new Scene(root, 600, 10);
            scene.getStylesheets().add(StandardComponents.stylesheetUrl());
            view.setText("""
                    root = BarChart(["Mon", "Tue"], [Series("Rain", [7, 18])], "grouped", "", "Rain (mm)")
                    """);
            view.flush();
            root.applyCss();
            root.layout();
            // Taller, the axis settles on a spacing of 2.5, whose labels are wider than "20".
            root.resize(600, 400);
            root.layout();
            root.layout();

            XYChart<String, Number> chart = chart(view);
            NumberAxis y = (NumberAxis) chart.getYAxis();
            assertEquals(2.5, y.getTickUnit());
            double labelsEnd = y.getWidth() - y.getTickLabelGap() - y.getTickLength();
            List<Text> labels = y.getChildrenUnmodifiable().stream()
                    .filter(Text.class::isInstance).map(Text.class::cast).toList();
            assertTrue(labels.stream().anyMatch(t -> t.getText().equals("17.5")), "labels: " + labels);
            for (var label : labels) {
                if (!label.isVisible()) continue;
                assertEquals(labelsEnd, label.getBoundsInParent().getMaxX(), 0.5, label.getText() + " ends at the tick");
            }
            double widest = labels.stream().mapToDouble(t -> t.getLayoutBounds().getWidth()).max().orElse(0);
            assertTrue(widest <= labelsEnd, "labels fit the axis");
        });
    }

    @Test
    void horizontalBarsHoverAlongTheVerticalAxis() {
        runOnFxAndWait(() -> {
            OpenUIView view = render("""
                    root = HorizontalBarChart(["North", "South"], [Series("Units", [3000000, 1500])])
                    """);
            XYChart<Number, String> chart = chart(view);
            Point2D north = overCategory(chart, (CategoryAxis) chart.getYAxis(), "North", true);
            var payload = ChartHover.hover(chart, north.getX(), north.getY());
            assertEquals("North", payload.label());
            assertEquals("3M", payload.items().get(0).value());
            NumberAxis x = (NumberAxis) chart.getXAxis();
            List<String> labels = x.getTickMarks().stream().map(t -> x.getTickLabelFormatter().toString(t.getValue())).toList();
            assertTrue(labels.stream().anyMatch(l -> l.endsWith("M")), "labels: " + labels);
        });
    }

    @Test
    void scatterSnapsToTheNearestPoint() {
        runOnFxAndWait(() -> {
            OpenUIView view = render("""
                    root = ScatterChart([ScatterSeries("Teams", [Point(10, 20), Point(40, 80)])], "Effort", "Impact")
                    """);
            @SuppressWarnings("unchecked")
            ScatterChart<Number, Number> chart = (ScatterChart<Number, Number>) view.lookup(".openui-chart");
            Point2D x = chart.getXAxis().localToScene(chart.getXAxis().getDisplayPosition(40), 0);
            Point2D y = chart.getYAxis().localToScene(0, chart.getYAxis().getDisplayPosition(80));
            var payload = ChartHover.hover(chart, x.getX() + 5, y.getY() - 5);
            assertEquals("Teams", payload.label());
            assertEquals(List.of("Effort", "Impact"), payload.items().stream().map(ChartHover.Item::name).toList());
            assertEquals(List.of("40", "80"), payload.items().stream().map(ChartHover.Item::value).toList());
        });
    }

    @Test
    void radialChartsNameTheSliceUnderThePointer() {
        runOnFxAndWait(() -> {
            OpenUIView pie = render("root = PieChart([\"Rent\", \"Food\"], [750, 250])");
            PieChart fxPie = (PieChart) pie.lookup(".openui-chart");
            Node food = fxPie.getData().get(1).getNode();
            var bounds = food.getBoundsInLocal();
            // Probe the food slice where its shape is, not just its bounding box.
            ChartHover.Payload hit = null;
            for (double fx = 0.1; fx < 1 && hit == null; fx += 0.1) {
                for (double fy = 0.1; fy < 1 && hit == null; fy += 0.1) {
                    Point2D local = new Point2D(bounds.getMinX() + bounds.getWidth() * fx, bounds.getMinY() + bounds.getHeight() * fy);
                    if (!food.contains(local)) continue;
                    Point2D scene = food.localToScene(local);
                    hit = ChartHover.hover(fxPie, scene.getX(), scene.getY());
                }
            }
            assertNotNull(hit);
            assertEquals("Food", hit.label());
            assertEquals("250", hit.items().get(0).value());

            OpenUIView donut = render("root = PieChart([\"Rent\", \"Food\"], [750, 250], \"donut\")");
            Canvas canvas = canvas(donut);
            double w = canvas.getWidth(), h = canvas.getHeight();
            double d = RadialCharts.PieChartComponent.pieDiameter(w, h, false);
            double cy = RadialCharts.PieChartComponent.pieTop(h, d, false) + d / 2;
            // Rent takes the first three quarters clockwise from twelve o'clock: right, bottom, left.
            Point2D right = canvas.localToScene(w / 2 + d * 0.4, cy);
            Point2D upperLeft = canvas.localToScene(w / 2 - d * 0.28, cy - d * 0.28);
            Point2D hole = canvas.localToScene(w / 2, cy);
            assertEquals("Rent", ChartHover.hover(canvas, right.getX(), right.getY()).label());
            assertEquals("Food", ChartHover.hover(canvas, upperLeft.getX(), upperLeft.getY()).label());
            assertNull(ChartHover.hover(canvas, hole.getX(), hole.getY()), "the donut hole has no slice");
        });
    }

    @Test
    void radarListsEverySeriesAtTheNearestAxis() {
        runOnFxAndWait(() -> {
            OpenUIView view = render("""
                    root = RadarChart(["Speed", "Power", "Range"], [Series("A", [3, 4, null]), Series("B", [5, 2, 1])])
                    """);
            Canvas canvas = canvas(view);
            double w = canvas.getWidth(), h = canvas.getHeight();
            // Speed is the axis at twelve o'clock.
            Point2D top = canvas.localToScene(RadialCharts.radarCenterX(w), RadialCharts.radarCenterY(h) - 20);
            var payload = ChartHover.hover(canvas, top.getX(), top.getY());
            assertEquals("Speed", payload.label());
            assertEquals(List.of("3", "5"), payload.items().stream().map(ChartHover.Item::value).toList());
        });
    }

    @Test
    void stackedBarShowsValueAndShare() {
        runOnFxAndWait(() -> {
            OpenUIView view = render("root = SingleStackedBarChart([\"Done\", \"Left\"], [12000, 4000])");
            Canvas canvas = canvas(view);
            Point2D left = canvas.localToScene(canvas.getWidth() * 0.9, canvas.getHeight() / 2);
            var payload = ChartHover.hover(canvas, left.getX(), left.getY());
            assertEquals("Left", payload.label());
            assertEquals(List.of("4.0K", "25.0%"), payload.items().stream().map(ChartHover.Item::value).toList());
        });
    }

    private static Canvas canvas(Parent view) {
        List<Canvas> found = new ArrayList<>();
        collect(view, Canvas.class, found);
        return found.get(0);
    }

    private static <T> void collect(Node node, Class<T> type, List<T> out) {
        if (type.isInstance(node)) out.add(type.cast(node));
        if (node instanceof Parent p) for (Node child : p.getChildrenUnmodifiable()) collect(child, type, out);
    }

    // ── The tooltip itself ───────────────────────────────────────────────────

    @Test
    void theTooltipShowsBesideThePointerWithTheThemeTokens() {
        runOnFxAndWait(() -> {
            OpenUIView view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            Stage stage = new Stage();
            stage.setScene(new Scene(new StackPane(view), 640, 480));
            stage.show();
            try {
                view.setDark(true);
                view.setText("root = BarChart([\"Q1\", \"Q2\"], [Series(\"Revenue\", [12000, 48000]), Series(\"Cost\", [9000, null])])");
                view.flush();
                view.applyCss();
                view.layout();
                XYChart<String, Number> chart = chart(view);
                Point2D q2 = overCategory(chart, (CategoryAxis) chart.getXAxis(), "Q2", false);
                ChartHover.hover(chart, q2.getX(), q2.getY());
                var tooltip = ChartHover.tooltip(chart);
                assertTrue(tooltip.isShowing());
                VBox panel = (VBox) tooltip.getGraphic();
                assertTrue(panel.getStyleClass().contains("openui-chart-tooltip"));
                assertTrue(panel.getStyleClass().contains("openui-dark"), "the panel carries the dark theme");
                List<Label> labels = new ArrayList<>();
                collect(panel, Label.class, labels);
                assertEquals(List.of("Q2", "Revenue", "48,000", "Cost", "No data"),
                        labels.stream().map(Label::getText).toList());
                assertFalse(panel.getStylesheets().isEmpty(), "the panel has the view's stylesheets");

                Point2D q1 = overCategory(chart, (CategoryAxis) chart.getXAxis(), "Q1", false);
                ChartHover.hover(chart, q1.getX(), q1.getY());
                assertTrue(tooltip.isShowing(), "moving to another category keeps the tooltip up");
                assertEquals("Q1", ((Label) ((VBox) tooltip.getGraphic()).getChildren().get(0)).getText());

                ChartHover.clear(chart);
                assertFalse(tooltip.isShowing());
            } finally {
                stage.close();
            }
        });
    }

    @Test
    void longTooltipsListFiveRowsAndCountTheRest() {
        var items = new ArrayList<ChartHover.Item>();
        for (int i = 0; i < 12; i++) items.add(new ChartHover.Item("S" + i, String.valueOf(i), javafx.scene.paint.Color.RED));
        runOnFxAndWait(() -> {
            VBox panel = ChartHover.content(new ChartHover.Payload("Mon", items), null);
            List<Label> labels = new ArrayList<>();
            collect(panel, Label.class, labels);
            assertEquals("7 more", labels.get(labels.size() - 1).getText());
            assertEquals(1 + 5 * 2 + 1, labels.size());
        });
    }
}
