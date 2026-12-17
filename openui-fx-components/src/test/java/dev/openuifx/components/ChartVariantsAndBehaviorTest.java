package dev.openuifx.components;

import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.UINode;
import dev.openuifx.components.charts.CartesianCharts;
import dev.openuifx.components.testdouble.FakeRenderContext;
import dev.openuifx.components.testdouble.FxTestSupport;
import dev.openuifx.components.testdouble.MapProps;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.ScatterChart;
import javafx.scene.chart.StackedBarChart;
import javafx.scene.chart.XYChart;
import javafx.scene.layout.VBox;
import javafx.scene.shape.ClosePath;
import javafx.scene.shape.CubicCurveTo;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;
import javafx.scene.shape.PathElement;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies LineChart and AreaChart curve geometries (linear, natural, step),
 * in-place updates & memoization, ScatterChart z-bubble scaling, PieChart appearance
 * switching, streaming empty states, and malformed chart inputs.
 */
class ChartVariantsAndBehaviorTest {

    private static ComponentRegistry registry;

    @BeforeAll
    static void setup() {
        FxTestSupport.ensureToolkit();
        registry = StandardComponents.createRegistry();
    }

    @Test
    void lineChartVariantsProduceDistinctLinearNaturalAndStepPathGeometry() {
        FxTestSupport.runOnFxAndWait(() -> {
            List<String> labels = List.of("Mon", "Tue", "Wed", "Thu");
            List<UINode> series = List.of(new UINode("Series", "s1",
                    MapProps.of("category", "Latency", "values", List.of(10, 40, 20, 60))));

            // 1. linear: MoveTo + straight LineTo segments (0 CubicCurveTo, no step-after double corners)
            List<PathElement> linearEls = renderLinePath("linear", labels, series);
            assertInstanceOf(MoveTo.class, linearEls.get(0));
            long linearLines = linearEls.stream().filter(LineTo.class::isInstance).count();
            assertTrue(linearLines >= 3 && linearLines <= 4, "Linear path should have 1 LineTo per segment, got " + linearLines);
            assertEquals(0, linearEls.stream().filter(CubicCurveTo.class::isInstance).count());

            // 2. natural: 1 MoveTo + 3 CubicCurveTo
            List<PathElement> naturalEls = renderLinePath("natural", labels, series);
            assertEquals(4, naturalEls.size(), "Natural spline path for 4 points should have MoveTo + 3 CubicCurveTo");
            assertInstanceOf(MoveTo.class, naturalEls.get(0));
            assertEquals(3, naturalEls.stream().filter(CubicCurveTo.class::isInstance).count());

            // 3. step (step-after): 1 MoveTo + 6 LineTo (horizontal then vertical per segment)
            List<PathElement> stepEls = renderLinePath("step", labels, series);
            assertEquals(7, stepEls.size(), "Step-after path for 4 points should have MoveTo + 6 LineTo");
            assertInstanceOf(MoveTo.class, stepEls.get(0));
            assertEquals(6, stepEls.stream().filter(LineTo.class::isInstance).count());
            MoveTo start = (MoveTo) stepEls.get(0);
            LineTo firstHoriz = (LineTo) stepEls.get(1);
            LineTo firstVert = (LineTo) stepEls.get(2);
            assertEquals(start.getY(), firstHoriz.getY(), 0.01, "Step-after first segment must stay horizontal at y0");
            assertEquals(firstHoriz.getX(), firstVert.getX(), 0.01, "Step-after second segment must jump vertically at x1");
            assertNotEquals(firstHoriz.getY(), firstVert.getY(), 1.0);
        });
    }

    @Test
    void areaChartVariantsRewriteBothLineAndClosedFillPaths() {
        FxTestSupport.runOnFxAndWait(() -> {
            List<String> labels = List.of("Q1", "Q2", "Q3", "Q4");
            List<UINode> series = List.of(new UINode("Series", "s1",
                    MapProps.of("category", "MRR", "values", List.of(100, 220, 180, 310))));

            for (String variant : List.of("linear", "natural", "step")) {
                FakeRenderContext ctx = new FakeRenderContext(registry);
                Node node = ctx.render(new UINode("AreaChart", "ac-" + variant, MapProps.of(
                        "labels", labels, "series", series, "variant", variant, "height", 240)));
                mountAndLayout(node);

                CartesianCharts.VariantAreaChart chart = (CartesianCharts.VariantAreaChart) node.lookup(".openui-chart");
                Group group = (Group) chart.getData().get(0).getNode();
                Path fill = (Path) group.getChildren().stream()
                        .filter(c -> c.getStyleClass().contains("chart-series-area-fill")).findFirst().orElseThrow();
                Path line = (Path) group.getChildren().stream()
                        .filter(c -> c.getStyleClass().contains("chart-series-area-line")).findFirst().orElseThrow();

                assertFalse(fill.getElements().isEmpty());
                assertInstanceOf(ClosePath.class, fill.getElements().get(fill.getElements().size() - 1));

                switch (variant) {
                    case "linear" -> {
                        assertEquals(0, line.getElements().stream().filter(CubicCurveTo.class::isInstance).count());
                        assertEquals(0, fill.getElements().stream().filter(CubicCurveTo.class::isInstance).count());
                    }
                    case "natural" -> {
                        assertEquals(3, line.getElements().stream().filter(CubicCurveTo.class::isInstance).count());
                        assertEquals(3, fill.getElements().stream().filter(CubicCurveTo.class::isInstance).count());
                    }
                    case "step" -> {
                        assertEquals(6, line.getElements().stream().filter(LineTo.class::isInstance).count());
                        assertEquals(8, fill.getElements().stream().filter(LineTo.class::isInstance).count(),
                                "Step fill: start vertical + 6 step segments + closing vertical to baseline");
                    }
                }
            }
        });
    }

    @Test
    void changingLineChartVariantUpdatesGeometryInPlaceWithoutReplacingSeries() {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);
            List<String> labels = List.of("A", "B", "C");
            List<Map<String, Object>> series = List.of(Map.of("category", "S", "values", List.of(10, 30, 15)));

            Node wrapper = ctx.render(new UINode("LineChart", "lc", MapProps.of(
                    "labels", labels, "series", series, "variant", "linear")));
            mountAndLayout(wrapper);
            CartesianCharts.VariantLineChart chart = (CartesianCharts.VariantLineChart) wrapper.lookup(".openui-chart");
            var originalSeries = chart.getData().get(0);
            var originalPoint = originalSeries.getData().get(0);

            // Switch variant linear -> natural and update value simultaneously
            Node same = ctx.render(new UINode("LineChart", "lc", MapProps.of(
                    "labels", labels,
                    "series", List.of(Map.of("category", "S", "values", List.of(12, 30, 15))),
                    "variant", "natural")));
            assertSame(wrapper, same);
            assertSame(originalSeries, chart.getData().get(0), "Series must be reused in place");
            assertSame(originalPoint, chart.getData().get(0).getData().get(0), "Point must be reused in place");
            assertEquals(12.0, originalPoint.getYValue());

            wrapper.applyCss();
            ((VBox) wrapper.getParent()).layout();
            Path path = (Path) originalSeries.getNode();
            assertEquals(2, path.getElements().stream().filter(CubicCurveTo.class::isInstance).count());
        });
    }

    @Test
    void barPieScatterChangedPropsAndZBubbleScalingWorkCorrectly() {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);

            // BarChart grouped -> stacked switches chart implementation cleanly
            UINode barGrouped = new UINode("BarChart", "bc", MapProps.of(
                    "labels", List.of("Q1", "Q2"),
                    "series", List.of(Map.of("category", "A", "values", List.of(10, 20))),
                    "variant", "grouped"));
            Node n1 = ctx.render(barGrouped);
            assertInstanceOf(BarChart.class, n1.lookup(".openui-chart"));

            UINode barStacked = new UINode("BarChart", "bc", MapProps.of(
                    "labels", List.of("Q1", "Q2"),
                    "series", List.of(Map.of("category", "A", "values", List.of(10, 20))),
                    "variant", "stacked"));
            Node n2 = ctx.render(barStacked);
            assertInstanceOf(StackedBarChart.class, n2.lookup(".openui-chart"));

            // PieChart donut circular -> semiCircular updates canvas height in place
            Node donutCirc = ctx.render(new UINode("PieChart", "pc", MapProps.of(
                    "labels", List.of("A", "B"), "values", List.of(60, 40),
                    "variant", "donut", "appearance", "circular")));
            Canvas pieCanvas = (Canvas) donutCirc.lookup("Canvas");
            assertEquals(220.0, pieCanvas.getHeight(), 0.01);

            Node donutSemi = ctx.render(new UINode("PieChart", "pc", MapProps.of(
                    "labels", List.of("A", "B"), "values", List.of(60, 40),
                    "variant", "donut", "appearance", "semiCircular")));
            assertSame(donutCirc, donutSemi);
            assertEquals(175.0, pieCanvas.getHeight(), 0.01);

            // ScatterChart scales point nodes proportionally to z
            Node scatterWrapper = ctx.render(new UINode("ScatterChart", "sc", MapProps.of(
                    "xLabel", "X", "yLabel", "Y",
                    "datasets", List.of(new UINode("ScatterSeries", "ss", MapProps.of(
                            "name", "Bubbles",
                            "points", List.of(
                                    new UINode("Point", "p1", MapProps.of("x", 1, "y", 10, "z", 5)),
                                    new UINode("Point", "p2", MapProps.of("x", 2, "y", 20, "z", 50))
                            )))))));
            mountAndLayout(scatterWrapper);
            @SuppressWarnings("unchecked")
            ScatterChart<Number, Number> scatter = (ScatterChart<Number, Number>) scatterWrapper.lookup(".openui-chart");
            Node smallPt = scatter.getData().get(0).getData().get(0).getNode();
            Node largePt = scatter.getData().get(0).getData().get(1).getNode();
            assertNotNull(smallPt);
            assertNotNull(largePt);
            assertTrue(largePt.getScaleX() > smallPt.getScaleX(),
                    "Larger z point should render with larger scale: " + smallPt.getScaleX() + " vs " + largePt.getScaleX());
        });
    }

    @Test
    void chartsHandlePartialStreamingAndMalformedInputsWithoutExceptions() {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);
            ctx.streaming = true;

            List<UINode> edgeCases = List.of(
                    new UINode("LineChart", "m1", MapProps.of("labels", List.of("A", "B"),
                            "series", List.of(Map.of("category", "S", "values", List.of("not-a-num", Double.NaN))),
                            "variant", "unknown-variant")),
                    new UINode("AreaChart", "m2", MapProps.of("labels", "not-a-list", "series", "bad")),
                    new UINode("BarChart", "m3", MapProps.of("labels", List.of(), "series", List.of())),
                    new UINode("HorizontalBarChart", "m4", MapProps.of("labels", List.of("Only"), "series", List.of())),
                    new UINode("RadarChart", "m5", MapProps.of("labels", List.of("A", "B"),
                            "series", List.of(Map.of("category", "S", "values", List.of(10, 20))))),
                    new UINode("PieChart", "m6", MapProps.of("labels", List.of("A"), "values", List.of(-5))),
                    new UINode("RadialChart", "m7", MapProps.of("labels", List.of(), "values", List.of())),
                    new UINode("SingleStackedBarChart", "m8", MapProps.of("labels", List.of("A"), "values", List.of(0))),
                    new UINode("ScatterChart", "m9", MapProps.of("datasets", List.of(Map.of("name", "Empty", "points", List.of("bad")))))
            );

            for (UINode node : edgeCases) {
                Node rendered = assertDoesNotThrow(() -> ctx.render(node), "Failed for " + node.type());
                assertNotNull(rendered);
                Node placeholder = rendered.lookup(".openui-chart-empty");
                assertNotNull(placeholder, "Expected empty placeholder for " + node.type());
                assertTrue(placeholder.isVisible(), "Expected visible empty state for " + node.type());
            }
        });
    }

    private List<PathElement> renderLinePath(String variant, List<String> labels, List<UINode> series) {
        FakeRenderContext ctx = new FakeRenderContext(registry);
        Node wrapper = ctx.render(new UINode("LineChart", "lc-" + variant, MapProps.of(
                "labels", labels, "series", series, "variant", variant, "height", 240)));
        mountAndLayout(wrapper);
        @SuppressWarnings("unchecked")
        XYChart<String, Number> chart = (XYChart<String, Number>) wrapper.lookup(".openui-chart");
        Path path = (Path) chart.getData().get(0).getNode();
        return List.copyOf(path.getElements());
    }

    private static void mountAndLayout(Node node) {
        VBox host = new VBox(node);
        host.getStyleClass().addAll("openui-fx", "openui-root");
        Scene scene = new Scene(host, 640, 320);
        scene.getStylesheets().add(StandardComponents.stylesheetUrl());
        host.applyCss();
        host.layout();
    }
}
