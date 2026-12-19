package dev.openuifx.components.charts;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.scene.Scene;
import javafx.scene.chart.Axis;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.ScrollPane;
import org.junit.jupiter.api.Test;

import java.util.List;

import static dev.openuifx.components.testdouble.FxTestSupport.runOnFxAndWait;
import static org.junit.jupiter.api.Assertions.*;

/**
 * A category array that streams in after its chart: the axis must show the finished categories.
 * The chunks are Claude Haiku 5.5's, from a recorded reply (examples' {@code live/} fixtures): the
 * chart's width settles while the series streams, then the weeks arrive a few at a time. The axis
 * took each new category list without recomputing its ticks, so the finished chart kept the ticks
 * of {@code ["W1", ..., "W9", "W"]} and spaced its twelve points for ten categories.
 */
class StreamedCategoryAxisTest {
    static final List<String> CHUNKS = List.of(
            "root = Stack([signupCard])\nsignupCard = Card([CardHeader(\"Weekly Signups\", \"Last 12 we",
            "eks\"), signupAr", "ea])\nsignupArea", " = AreaChart(we", "eks, [Series(\"",
            "Signups\", [42, 48", ", 55, ", "51, 60,", " 67, 72", ", 69, ", "78, 85,", " 91, 97",
            "])], \"natural", "\", \"Week\",", " \"Signups\")", "\nweeks =",
            " [\"W1\", \"", "W2\", \"W3", "\", \"W4\", \"", "W5\", \"W6\",", " \"W7\", \"W8",
            "\", \"W9\", \"W", "10\", \"W11\", \"", "W12\"]\n");

    static final List<String> WEEKS = List.of("W1", "W2", "W3", "W4", "W5", "W6", "W7", "W8", "W9", "W10", "W11", "W12");

    @Test
    void ticksFollowCategoriesThatStreamAfterTheChart() {
        for (String kind : List.of("AreaChart", "LineChart", "BarChart", "HorizontalBarChart")) {
            boolean bars = kind.endsWith("BarChart");
            runOnFxAndWait(() -> {
                var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
                var scroll = new ScrollPane(view);
                scroll.setFitToWidth(true);
                new Scene(scroll, 520, 700).getStylesheets().add(StandardComponents.stylesheetUrl());
                // The skin puts the view in the scene.
                scroll.applyCss();
                scroll.layout();
                for (String chunk : CHUNKS) {
                    // Bar charts take "grouped" where curves take "natural"; the chunks stay where Haiku cut them.
                    view.push(chunk.replace("AreaChart", kind).replace("\"natural", bars ? "\"grouped" : "\"natural"));
                    frame(view);
                }
                view.finish();
                frame(view);
                var chart = (XYChart<?, ?>) view.lookup(".openui-chart");
                assertEquals(List.of(), view.getErrors(), kind);
                var axis = (CategoryAxis) (chart.getXAxis() instanceof CategoryAxis x ? x : chart.getYAxis());
                double length = axis.getSide().isVertical() ? axis.getHeight() : axis.getWidth();
                assertEquals(WEEKS, axis.getCategories(), kind);
                assertEquals(WEEKS, ticks(axis), kind + " shows a tick for each week");
                // The last week sits inside the axis, one category spacing from the end.
                double last = axis.getDisplayPosition("W12");
                assertTrue(last > 0 && last < length, kind + " W12 at " + last + " of " + length);
                assertEquals(axis.getCategorySpacing(), Math.abs(last - axis.getDisplayPosition("W11")), 0.5, kind);
            });
        }
    }

    private static List<String> ticks(Axis<String> axis) {
        return axis.getTickMarks().stream().map(Axis.TickMark::getValue).toList();
    }

    private static void frame(OpenUIView view) {
        view.flush();
        view.getScene().getRoot().applyCss();
        view.getScene().getRoot().layout();
    }
}
