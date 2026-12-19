package dev.openuifx.components;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.testdouble.FxTestSupport;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

class StreamingGeometryTest {
    private static OpenUIView view() { return view(false); }

    @SuppressWarnings("deprecation") // Keep covering the legacy pending-slot option.
    private static OpenUIView view(boolean hold) {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        if (hold) view.setHoldPendingSlots(true);
        view.setToolProvider((name, params) -> CompletableFuture.completedFuture("ok"));
        new Scene(view, 960, 1800);
        return view;
    }

    private static void frame(OpenUIView view, String chunk) {
        if (chunk == null) view.finish();
        else view.push(chunk);
        view.flush();
        view.applyCss();
        view.layout();
    }

    private static void collect(Node node, Map<Control, Double> positions) {
        if (!node.isVisible() || node.getOpacity() == 0) return;
        if (node instanceof Control control) {
            var bounds = control.localToScene(control.getLayoutBounds());
            if (bounds.intersects(0, 0, 960, 1800)) positions.put(control, bounds.getMinY());
        }
        if (node instanceof Parent parent)
            for (Node child : parent.getChildrenUnmodifiable()) collect(child, positions);
    }

    // Same sampling as InteractionBenchmark, without the clock, Robot or entrance fades.
    @ParameterizedTest
    @CsvSource({"01-ops-dashboard,180,false", "02-flight-booking,300,false", "03-trip-itinerary,32,false",
            "04-analytics-report,100,false", "05-settings-panel,185,false", "06-product-catalog,240,false",
            "07-monid-live-data,18,false",
            "01-ops-dashboard,180,true", "02-flight-booking,300,true", "03-trip-itinerary,32,true",
            "04-analytics-report,100,true", "05-settings-panel,185,true", "06-product-catalog,240,true",
            "07-monid-live-data,18,true"})
    void displacementBudget(String demo, int budget, boolean hold) throws IOException {
        String source = Files.readString(Path.of("../examples/src/main/resources/dev/openuifx/examples/demos",
                demo + ".openui"));
        FxTestSupport.runOnFxAndWait(() -> {
            var view = view(hold);
            Map<Control, Double> previous = Map.of();
            double movement = 0;
            for (int i = 0; ; i += 4) {
                frame(view, i >= source.length() ? null : source.substring(i, Math.min(i + 4, source.length())));
                var positions = new IdentityHashMap<Control, Double>();
                collect(view, positions);
                for (var entry : positions.entrySet()) {
                    double y = entry.getValue();
                    movement += Math.abs(previous.getOrDefault(entry.getKey(), y) - y);
                }
                previous = positions;
                if (i >= source.length()) break;
            }
            assertTrue(previous.size() > 3);
            System.out.println("Displacement " + demo + " hold=" + hold + ": " + movement + " px");
            assertTrue(movement <= budget, demo + " moved " + movement + " px");
        });
    }

    private static java.util.List<Region> placeholders(OpenUIView view) {
        return view.lookupAll(".openui-pending-slot").stream().map(Region.class::cast).toList();
    }

    private static double top(Node node) {
        return node.localToScene(node.getLayoutBounds()).getMinY();
    }

    @Test
    void pendingFormReservesSpaceThenReleasesIt() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = view(true);
            frame(view, "root = Card([Form(\"demo\", actions, [field]), TextContent(\"Waiting\")])\n");
            var slots = placeholders(view);
            assertEquals(1, slots.size());
            var slot = slots.get(0);
            assertTrue(slot.getHeight() >= 100, "held " + slot.getHeight());
            assertFalse(slot.isFocusTraversable());
            assertTrue(slot.isMouseTransparent());
            Node status = view.lookup(".openui-text-content");
            assertTrue(top(status) > top(slot));
            frame(view, "field = FormControl(\"Name\", Input(\"name\"))\nactions = Buttons([Button(\"Save\")])\n");
            assertTrue(placeholders(view).isEmpty());
            assertNotNull(view.lookup(".openui-form"));
            assertSame(status, view.lookup(".openui-text-content"));
            frame(view, null);
            assertEquals(Region.USE_COMPUTED_SIZE, ((Region) view.lookup(".openui-form")
                    .getProperties().get("openui.form.buttons")).getMinHeight());
        });
    }

    @Test
    void unresolvedReferencesHoldNoPlaceByDefault() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = view();
            frame(view, "root = Stack([hdr, chart, form, note])\nnote = TextContent(\"Footnote\")\n");
            assertTrue(placeholders(view).isEmpty(), "spec §4 rule 5");
            frame(view, "root2 = Card([Form(\"demo\", actions, [field]), TextContent(\"Waiting\")])\n");
            assertTrue(placeholders(view).isEmpty());
        });
    }

    @Test
    void resolvedInlineChildrenHoldNoPlace() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = view();
            frame(view, "root = Card([Buttons([Button(\"A\")]), TextContent(\"Trailing\")])\n");
            assertTrue(placeholders(view).isEmpty());
            Node trailing = view.lookup(".openui-text-content");
            double before = top(trailing);
            frame(view, null);
            assertEquals(before, top(trailing));
        });
    }

    @Test
    void unresolvedReferencesHoldTheirPlacesInOrder() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = view(true);
            frame(view, "root = Stack([hdr, chart, tbl, note])\nnote = TextContent(\"Footnote\")\n");
            var slots = placeholders(view);
            assertEquals(3, slots.size());
            Node note = view.lookup(".openui-text-content");
            for (var slot : slots) {
                assertFalse(slot.isFocusTraversable());
                assertTrue(top(slot) < top(note));
            }
            frame(view, "hdr = TextContent(\"Heading\")\n");
            assertEquals(2, placeholders(view).size());
            frame(view, "chart = BarChart([\"A\"], [Series(\"Units\", [5])])\n");
            var held = placeholders(view);
            assertEquals(1, held.size());
            assertTrue(top(held.get(0)) > top(view.lookup(".openui-chart-container")));
            frame(view, null);
            assertTrue(placeholders(view).isEmpty(), "the stream ended with tbl undefined");
        });
    }

    @Test
    void placeholderSurvivesFramesWhileItsReferenceIsPending() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = view(true);
            frame(view, "root = Stack([a, b])\nb = TextContent(\"B");
            var slot = placeholders(view).get(0);
            frame(view, "ee\")\n");
            assertSame(slot, placeholders(view).get(0));
        });
    }

    @Test
    void autoFollowReservesDefaultPanelUntilFinish() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = view();
            frame(view, "root = Tabs([a,b])\na = TabItem(\"a\",\"One\",[TextContent(\"First\")])\n");
            assertEquals("First", view.lookup(".openui-text-content").getAccessibleText());
            double height = view.lookup(".openui-tabs").getLayoutBounds().getHeight();
            frame(view, "b = TabItem(\"b\",\"Two\",[TextContent(\"Second\"), TextContent(\"More\")])\n");
            assertEquals("Second", view.lookup(".openui-text-content").getAccessibleText());
            assertNotNull(view.lookup(".openui-tab-preview"));
            assertEquals(height, view.lookup(".openui-tabs").getLayoutBounds().getHeight());
            frame(view, null);
            assertNull(view.lookup(".openui-tab-preview"));
            assertEquals("First", view.lookup(".openui-text-content").getAccessibleText());
        });
    }

    @Test
    void emptyChartAndImageKeepTheirBoxes() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = view();
            frame(view, "root = Stack([BarChart([\"A\"], [data], \"grouped\", \"\", \"\", 210), Image(\"\",\"Alt\")])\n");
            var image = (Region) view.lookup(".openui-image-frame");
            double height = image.getHeight();
            assertTrue(height > 0);
            assertEquals(210, ((Region) view.lookup(".openui-chart-empty")).getHeight());
            frame(view, "data = Series(\"Units\",[5])\n");
            assertEquals(210, ((Region) view.lookup(".openui-chart")).getHeight());
            frame(view, null);
            assertEquals(height, image.getHeight());
        });
    }

    @Test
    void emptyTableReservesHeader() {
        FxTestSupport.runOnFxAndWait(() -> {
            var view = view();
            frame(view, "root = Table([column])\n");
            Node label = view.lookup(".openui-table-empty");
            double y = label.localToScene(0, 0).getY();
            frame(view, "column = Col(\"Name\",[])\n");
            assertSame(label, view.lookup(".openui-table-empty"));
            assertEquals(y, label.localToScene(0, 0).getY(), 4);
        });
    }
}
