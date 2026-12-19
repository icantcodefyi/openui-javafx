package dev.openuifx.components.charts;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import dev.openuifx.components.support.ChartDataSupport;
import javafx.scene.Scene;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.XYChart;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static dev.openuifx.components.testdouble.FxTestSupport.runOnFxAndWait;
import static org.junit.jupiter.api.Assertions.*;

/** Rows that share a label, such as posts grouped by subreddit, each keep their own band, as in react-ui. */
class RepeatedCategoryTest {

    @Test
    void everyCartesianChartDrawsEachRowWhenLabelsRepeat() {
        runOnFxAndWait(() -> {
            for (String chart : new String[]{"BarChart", "LineChart", "AreaChart", "HorizontalBarChart"}) {
                OpenUIView view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
                new Scene(view, 640, 420);
                view.setText("root = Stack([" + chart + "([\"A\", \"B\", \"A\"], [Series(\"Score\", [1, 2, 3])])])\n");
                view.flush();
                view.applyCss();
                view.layout();
                assertTrue(view.getErrors().isEmpty(), () -> chart + ": " + view.getErrors());
                var fx = (XYChart<?, ?>) view.lookup(".openui-chart");
                var axis = (CategoryAxis) (chart.startsWith("Horizontal") ? fx.getYAxis() : fx.getXAxis());
                assertEquals(3, axis.getCategories().size(), chart);
                assertEquals(List.of("A", "B", "A"), axis.getCategories().stream().map(ChartDataSupport::label).toList(), chart);
                assertEquals(3, fx.getData().get(0).getData().size(), chart);
            }
        });
    }

    @Test
    void labelsThatDoNotRepeatAreKeptAsTheyAre() {
        var labels = List.of("Mon", "Tue");
        assertSame(labels, new ChartDataSupport.Chart2D(labels, List.of()).labels());
        var repeated = new ChartDataSupport.Chart2D(List.of("x", "x", "x"), List.of()).labels();
        assertEquals(3, Set.copyOf(repeated).size());
        assertEquals(List.of("x", "x", "x"), repeated.stream().map(ChartDataSupport::label).toList());
    }
}
