package dev.openuifx.components.charts;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.layout.GridPane;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static dev.openuifx.components.testdouble.FxTestSupport.runOnFxAndWait;
import static org.junit.jupiter.api.Assertions.*;

/**
 * A long data literal streamed into a Table and a BarChart, the shape an independent judge measured.
 * The table shows one page and the chart appends bars in place, so a frame styles and lays out a few
 * new nodes instead of every bar. These tests check structure, not time.
 */
class StreamingTableChartTest {
    private static final int ROWS = 400;

    /** {@code root} first, then the Table and the BarChart, then the rows they pluck, streamed last. */
    static String program(int rows) {
        var sb = new StringBuilder("""
                root = Stack([Card([CardHeader("Orders", "Revenue by order"), orders]), Card([sales])])
                orders = Table([Col("Order", rows.id), Col("Region", rows.region), \
                Col("Units", rows.units, "number"), Col("Revenue", rows.revenue, "number")])
                sales = BarChart(rows.id, [Series("Revenue", rows.revenue)])
                rows = [""");
        String[] regions = {"US-East", "US-West", "EU-West", "EU-North", "AP-South"};
        for (int i = 0; i < rows; i++) {
            sb.append(i == 0 ? "" : ", ").append(String.format(Locale.ROOT,
                    "{id: \"A-%04d\", region: \"%s\", units: %d, revenue: %d}",
                    i + 1, regions[i % regions.length], 3 + (i * 7) % 40, 1200 + (i * 373) % 9000));
        }
        return sb.append("]\n").toString();
    }

    private static OpenUIView view(double width, double height) {
        OpenUIView view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        var scroll = new ScrollPane(view);
        scroll.setFitToWidth(true);
        Scene scene = new Scene(scroll, width, height);
        scene.getStylesheets().add(StandardComponents.stylesheetUrl());
        // The skin puts the view in the scene.
        scroll.applyCss();
        scroll.layout();
        return view;
    }

    private static void frame(OpenUIView view) {
        view.flush();
        view.getScene().getRoot().applyCss();
        view.getScene().getRoot().layout();
    }

    @SuppressWarnings("unchecked")
    private static XYChart<String, Number> chart(OpenUIView view) {
        return (XYChart<String, Number>) view.lookup(".openui-chart");
    }

    private static List<Node> bars(OpenUIView view) {
        var chart = chart(view);
        if (chart == null || chart.getData().isEmpty()) return List.of();
        return chart.getData().get(0).getData().stream().map(XYChart.Data::getNode).toList();
    }

    @Test
    void streamedRowsAppendBarsAndTheTableAttachesOnePage() {
        runOnFxAndWait(() -> {
            OpenUIView view = view(960, 720);
            String source = program(ROWS);
            Set<Node> created = Collections.newSetFromMap(new IdentityHashMap<>());
            List<Node> early = null;
            for (int i = 0; i < source.length(); i += 8) {
                view.push(source.substring(i, Math.min(source.length(), i + 8)));
                frame(view);
                List<Node> bars = bars(view);
                created.addAll(bars);
                if (early == null && bars.size() > 50) early = bars.subList(0, 50);
            }
            view.finish();
            frame(view);
            assertTrue(view.getErrors().isEmpty(), view.getErrors().toString());

            List<Node> bars = bars(view);
            assertEquals(ROWS, bars.size());
            assertNotNull(early);
            for (int i = 0; i < early.size(); i++) assertSame(early.get(i), bars.get(i), "bar " + i + " was kept");
            // A rebuild on every change created all bars again, about 80,000 for this stream. In place, a
            // bar is created again only while its category is still a streaming string.
            assertTrue(created.size() < 3 * ROWS, "bars created " + created.size());
            // 400 bars in 960 px are about 1 px wide, too narrow for a readout. A bar added while the
            // chart still had few, wide bars made one and hides it; a bar added later never made one.
            for (int i = 0; i < bars.size(); i++) {
                var bar = assertInstanceOf(CartesianCharts.ValueBar.class, bars.get(i));
                if (bar.readout() != null) assertFalse(bar.readout().isVisible(), "readout " + i);
                if (i >= 200) assertTrue(bar.getChildrenUnmodifiable().isEmpty(), "bar " + i + " has children");
            }

            // The table pages its rows: four headers and one page of ten rows, two nodes per cell.
            var grid = assertInstanceOf(GridPane.class, view.lookup(".openui-table-grid"));
            assertEquals(4 + 10 * 4, grid.getChildren().size());
            assertEquals(4 + 10 * 4, view.lookupAll(".openui-table-grid .label").size());
            assertEquals("1 / 40", ((Label) view.lookup(".openui-table-page-label")).getText());
            // The axis has a tick for each of the 400 categories, as a fresh render does; JavaFX shows
            // the labels that fit. A stale axis kept the ticks of an early frame (StreamedCategoryAxisTest).
            var axis = chart(view).getXAxis();
            assertEquals(ROWS, axis.getTickMarks().size());
            // Only the bars added while bars were wide hold a hidden readout, so the stream ends within
            // a few dozen nodes of a fresh render. When every bar held one, the stream had 400 more.
            OpenUIView fresh = view(960, 720);
            fresh.push(source);
            fresh.finish();
            frame(fresh);
            assertTrue(nodes(view) < nodes(fresh) + 60, "nodes " + nodes(view) + ", fresh " + nodes(fresh));
        });
    }

    @Test
    void barsUpdatedInPlaceMatchAFreshRender() {
        runOnFxAndWait(() -> {
            String small = "root = Stack([a, b])\n"
                    + "a = BarChart([\"Jan\", \"Feb\", \"Mar\", \"Apr\"], [Series(\"Desktop\", [120, 340, 560, 80]), "
                    + "Series(\"Mobile\", [200, 100, 50, 300])])\n"
                    + "b = BarChart([\"Q1\", \"Q2\", \"Q3\"], [Series(\"Desktop\", [12000, 3, 99.5]), "
                    + "Series(\"Mobile\", [4, null, 8])], \"grouped\", \"Quarter\", \"Units\", 240, "
                    + "{Desktop: \"x\", Mobile: \"x\"})\n";
            List<String> finals = List.of(program(30), small, small.replace("340", "34"),
                    small.replace("\"Feb\"", "\"Feb.\""), small.replace(", 80]", "]"));
            for (int chunk : new int[]{1, 3, 7}) {
                for (String text : finals) {
                    OpenUIView streamed = view(960, 1400);
                    // Stream the first final text, then replace it, so edits reach charts already on screen.
                    String first = finals.get(0).equals(text) ? text : small;
                    for (int i = 0; i < first.length(); i += chunk) {
                        streamed.push(first.substring(i, Math.min(first.length(), i + chunk)));
                        frame(streamed);
                    }
                    streamed.finish();
                    frame(streamed);
                    streamed.setText(text);
                    frame(streamed);

                    OpenUIView fresh = view(960, 1400);
                    fresh.setText(text);
                    frame(fresh);
                    assertEquals(describe(fresh), describe(streamed), "chunk " + chunk + ": " + text);
                }
            }
        });
    }

    @Test
    void aChangedValueKeepsItsBarAndUpdatesTheReadout() {
        runOnFxAndWait(() -> {
            OpenUIView view = view(960, 720);
            String before = "root = BarChart([\"Jan\", \"Feb\", \"Mar\"], [Series(\"Units\", [120, 340, 560])])";
            view.setText(before);
            frame(view);
            List<Node> bars = bars(view);
            var feb = (CartesianCharts.ValueBar) bars.get(1);
            assertNotNull(feb.readout(), "a wide bar has a readout");
            assertEquals("340", feb.readout().getText());

            view.setText(before.replace("340", "345").replace("560]", "560, 90]").replace("\"Mar\"]", "\"Mar\", \"Apr\"]"));
            frame(view);
            List<Node> after = bars(view);
            assertEquals(4, after.size());
            for (int i = 0; i < 3; i++) assertSame(bars.get(i), after.get(i));
            assertEquals("345", feb.readout().getText());
            assertTrue(feb.readout().isVisible());
        });
    }

    /** Each chart's series, points, bar style classes, bounds and readouts, as text. */
    private static String describe(OpenUIView view) {
        var sb = new StringBuilder();
        for (Node n : view.lookupAll(".openui-chart")) {
            @SuppressWarnings("unchecked") var chart = (XYChart<String, Number>) n;
            sb.append("chart ").append(((CategoryAxis) chart.getXAxis()).getCategories()).append('\n');
            for (var series : chart.getData()) {
                sb.append(" series ").append(series.getName()).append('\n');
                for (var point : series.getData()) {
                    Node bar = point.getNode();
                    sb.append("  ").append(point.getXValue()).append('=').append(point.getYValue())
                            .append(' ').append(bar.getStyleClass()).append(' ').append(bar.getBoundsInParent());
                    // A bar that was once wide keeps its hidden readout; only a shown one is drawn.
                    if (bar instanceof CartesianCharts.ValueBar value && value.readout() != null
                            && value.readout().isVisible()) {
                        sb.append(" readout ").append(value.readout().getText()).append(' ')
                                .append(value.readout().getBoundsInParent());
                    }
                    sb.append('\n');
                }
            }
        }
        return sb.toString();
    }

    private static int nodes(Node node) {
        int count = 1;
        if (node instanceof Parent parent) for (Node child : parent.getChildrenUnmodifiable()) count += nodes(child);
        return count;
    }
}
