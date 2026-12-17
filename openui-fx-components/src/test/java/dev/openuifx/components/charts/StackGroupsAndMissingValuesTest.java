package dev.openuifx.components.charts;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.StackedBarChart;
import javafx.scene.chart.XYChart;
import javafx.scene.shape.ClosePath;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;
import javafx.scene.shape.PathElement;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static dev.openuifx.components.testdouble.FxTestSupport.runOnFxAndWait;
import static org.junit.jupiter.api.Assertions.*;

/**
 * BarChart {@code stackGroups} from react-ui 0.20.5 (#1956) and the missing-value rules of
 * react-ui #1772: a null is a gap in line, area and radar charts, never a point at zero.
 */
class StackGroupsAndMissingValuesTest {

    private static OpenUIView render(String program) {
        OpenUIView view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        Scene scene = new Scene(view, 640, 420);
        scene.getStylesheets().add(StandardComponents.stylesheetUrl());
        view.setText(program);
        view.flush();
        view.applyCss();
        view.layout();
        return view;
    }

    @SuppressWarnings("unchecked")
    private static XYChart<String, Number> chart(OpenUIView view) {
        return (XYChart<String, Number>) view.lookup(".openui-chart");
    }

    private static String bars(String variant, String groups) {
        return "root = Stack([BarChart([\"Mon\"], [Series(\"Desktop\", [11]), Series(\"Android\", [10]), "
                + "Series(\"iOS\", [9])], " + variant + ", \"\", \"\", 260" + (groups == null ? "" : ", " + groups)
                + ")])\n";
    }

    private static Node bar(XYChart<String, Number> chart, int series) {
        return chart.getData().get(series).getData().get(0).getNode();
    }

    @Test
    void seriesWithTheSameStackIdShareOneBar() {
        runOnFxAndWait(() -> {
            OpenUIView view = render(bars("\"grouped\"", "{Android: \"mobile\", iOS: \"mobile\"}"));
            var chart = (CartesianCharts.GroupedBarChart) chart(view);
            assertEquals(List.of(List.of(0), List.of(1, 2)), chart.slots());
            assertEquals(Map.of("Android", "mobile", "iOS", "mobile"), chart.getStackGroups());

            Node desktop = bar(chart, 0), android = bar(chart, 1), ios = bar(chart, 2);
            assertNotEquals(desktop.getLayoutX(), android.getLayoutX(), 0.5, "Desktop keeps its own slot");
            assertEquals(android.getLayoutX(), ios.getLayoutX(), 0.01, "Android and iOS share a slot");
            assertEquals(android.getLayoutY(), ios.getLayoutY() + ios.getLayoutBounds().getHeight(), 0.5,
                    "iOS stacks on top of Android");
            // Two slots split the band, so each bar is wider than a third of it.
            assertTrue(android.getLayoutBounds().getWidth() > desktop.getLayoutBounds().getWidth() - 0.5);
            assertTrue(((NumberAxis) chart.getYAxis()).getUpperBound() >= 19, "the axis covers the 19 stack");
        });
    }

    @Test
    void withoutSharedIdsEverySeriesKeepsItsOwnSlot() {
        runOnFxAndWait(() -> {
            for (String groups : new String[]{null, "{Android: \"a\", iOS: \"b\"}", "{}"}) {
                var chart = (CartesianCharts.GroupedBarChart) chart(render(bars("\"grouped\"", groups)));
                assertEquals(3, chart.slots().size(), String.valueOf(groups));
                double[] xs = chart.getData().stream()
                        .mapToDouble(s -> s.getData().get(0).getNode().getLayoutX()).distinct().toArray();
                assertEquals(3, xs.length, String.valueOf(groups));
            }
        });
    }

    @Test
    void nullVariantIsGroupedAndStackedIgnoresStackGroups() {
        runOnFxAndWait(() -> {
            var grouped = (CartesianCharts.GroupedBarChart) chart(render(bars("null", "{Android: \"m\", iOS: \"m\"}")));
            assertEquals(2, grouped.slots().size());

            var stacked = chart(render(bars("\"stacked\"", "{Android: \"m\", iOS: \"m\"}")));
            assertInstanceOf(StackedBarChart.class, stacked);
            var plain = chart(render(bars("\"stacked\"", null)));
            for (int s = 0; s < 3; s++) {
                assertEquals(bar(plain, s).getBoundsInParent(), bar(stacked, s).getBoundsInParent());
            }
        });
    }

    @Test
    void negativeValuesStackDownwardFromZero() {
        runOnFxAndWait(() -> {
            OpenUIView view = render("root = Stack([BarChart([\"Q1\"], [Series(\"A\", [6]), Series(\"B\", [4]), "
                    + "Series(\"C\", [-3])], \"grouped\", \"\", \"\", 260, {A: \"s\", B: \"s\", C: \"s\"})])\n");
            var chart = (CartesianCharts.GroupedBarChart) chart(view);
            NumberAxis y = (NumberAxis) chart.getYAxis();
            double zero = y.getDisplayPosition(0);
            Node a = bar(chart, 0), b = bar(chart, 1), c = bar(chart, 2);
            assertEquals(zero, a.getLayoutY() + a.getLayoutBounds().getHeight(), 0.5);
            assertEquals(a.getLayoutY(), b.getLayoutY() + b.getLayoutBounds().getHeight(), 0.5);
            assertEquals(zero, c.getLayoutY(), 0.5, "the negative segment hangs from zero");
            assertTrue(y.getLowerBound() <= -3 && y.getUpperBound() >= 10);
        });
    }

    @Test
    void changingStackGroupsRelaysOutTheSameChart() {
        runOnFxAndWait(() -> {
            OpenUIView view = render(bars("\"grouped\"", null));
            var chart = (CartesianCharts.GroupedBarChart) chart(view);
            view.setText(bars("\"grouped\"", "{Desktop: \"all\", Android: \"all\", iOS: \"all\"}"));
            view.flush();
            view.applyCss();
            view.layout();
            assertSame(chart, chart(view));
            assertEquals(1, chart.slots().size());
            assertTrue(((NumberAxis) chart.getYAxis()).getUpperBound() >= 30);
        });
    }

    private static long count(List<PathElement> elements, Class<?> type) {
        return elements.stream().filter(type::isInstance).count();
    }

    @Test
    void aNullBreaksTheLineInsteadOfBridgingOrDroppingToZero() {
        runOnFxAndWait(() -> {
            for (String variant : List.of("linear", "natural", "step")) {
                OpenUIView view = render("root = Stack([LineChart([\"a\", \"b\", \"c\", \"d\"], "
                        + "[Series(\"s\", [10, null, 30, 40])], \"" + variant + "\")])\n");
                var chart = chart(view);
                Path line = (Path) chart.getData().get(0).getNode();
                // Upstream draws M0,90ZM200,70L300,60: a lone point, then the run after the gap.
                assertEquals(2, count(line.getElements(), MoveTo.class), variant);
                assertInstanceOf(MoveTo.class, line.getElements().get(1), variant + ": the lone point is a bare move");
                double zero = ((NumberAxis) chart.getYAxis()).getDisplayPosition(0);
                for (PathElement e : line.getElements()) {
                    if (e instanceof LineTo to) assertNotEquals(zero, to.getY(), 0.5, variant);
                }
            }
            OpenUIView zero = render("root = Stack([LineChart([\"a\", \"b\", \"c\"], [Series(\"s\", [10, 0, 30])])])\n");
            Path line = (Path) chart(zero).getData().get(0).getNode();
            assertEquals(1, count(line.getElements(), MoveTo.class), "a literal 0 still plots");
        });
    }

    @Test
    void aNullBreaksTheAreaIntoSeparateClosedPieces() {
        runOnFxAndWait(() -> {
            OpenUIView view = render("root = Stack([AreaChart([\"a\", \"b\", \"c\", \"d\", \"e\"], "
                    + "[Series(\"s\", [10, 20, null, 30, 40])])])\n");
            Group group = (Group) chart(view).getData().get(0).getNode();
            Path fill = null, line = null;
            for (Node child : group.getChildren()) {
                if (child.getStyleClass().contains("chart-series-area-fill")) fill = (Path) child;
                if (child.getStyleClass().contains("chart-series-area-line")) line = (Path) child;
            }
            assertNotNull(fill);
            assertNotNull(line);
            assertEquals(2, count(fill.getElements(), ClosePath.class));
            assertEquals(2, count(line.getElements(), MoveTo.class));
        });
    }

    @Test
    void radarRunsMatchUpstreamRadarPresentRuns() {
        assertNull(RadialCharts.presentRuns(new boolean[]{true, true, true, true}));
        assertEquals(List.of(List.of(2, 3, 0)), runs(true, false, true, true));
        assertEquals(List.of(List.of(2), List.of(0)), runs(true, false, true, false));
        assertEquals(List.of(), runs(false, false, false));
    }

    private static List<List<Integer>> runs(boolean... present) {
        return RadialCharts.presentRuns(present).stream()
                .map(run -> Arrays.stream(run).boxed().toList()).toList();
    }

    @Test
    void aRadarWithAMissingAxisRendersWithoutErrors() {
        runOnFxAndWait(() -> {
            OpenUIView view = render("root = Stack([RadarChart([\"a\", \"b\", \"c\", \"d\"], "
                    + "[Series(\"s\", [50, null, 50, 50])])])\n");
            javafx.scene.canvas.Canvas canvas = (javafx.scene.canvas.Canvas) view.lookup("Canvas");
            assertNotNull(canvas);
            assertTrue(view.getErrors().isEmpty());
        });
    }
}
