package dev.openuifx.components.charts;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.Theme;
import dev.openuifx.api.Themes;
import dev.openuifx.components.StandardComponents;
import javafx.scene.canvas.Canvas;
import javafx.scene.image.PixelFormat;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Arrays;
import java.util.List;

import static dev.openuifx.components.testdouble.FxTestSupport.runOnFxAndWait;
import static org.junit.jupiter.api.Assertions.*;

class CanvasThemeTest {
    private record CustomTheme(String token) implements Theme {
        public String accent() { return Themes.LIGHT.accent(); }
        public String foreground() { return token.equals("foreground") ? "#ff0000" : Themes.LIGHT.foreground(); }
        public String muted() { return token.equals("muted") ? "#ff0000" : Themes.LIGHT.muted(); }
        public String surface() { return token.equals("surface") ? "#ff0000" : Themes.LIGHT.surface(); }
        public String border() { return token.equals("border") ? "#ff0000" : Themes.LIGHT.border(); }
        public List<String> palette() { return Themes.LIGHT.palette(); }
        public boolean dark() { return false; }
    }

    private static int[] pixels(Canvas canvas) {
        var image = canvas.snapshot(null, null);
        int w = (int) image.getWidth(), h = (int) image.getHeight();
        int[] pixels = new int[w * h];
        image.getPixelReader().getPixels(0, 0, w, h, PixelFormat.getIntArgbInstance(), pixels, 0, w);
        return pixels;
    }

    @ParameterizedTest
    @CsvSource({"radar,border", "radar,muted", "radar,surface", "pie,border", "pie,muted", "pie,surface", "pie,foreground"})
    void redrawsWhenOneThemeTokenChanges(String chart, String token) {
        runOnFxAndWait(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            view.setText(chart.equals("radar")
                    ? "root = RadarChart([\"Speed\", \"Range\", \"Grip\"], [Series(\"Trail\", [6, 9, 10])])"
                    : "root = PieChart([\"Land\", \"Water\"], [71, 29], \"donut\")");
            view.flush();
            String key = "openui." + chart + ".canvas";
            Canvas canvas = (Canvas) view.lookup(".openui-chart-container").getProperties().get(key);
            int[] before = pixels(canvas);
            view.setTheme(new CustomTheme(token));
            view.flush();
            assertSame(canvas, view.lookup(".openui-chart-container").getProperties().get(key));
            assertFalse(Arrays.equals(before, pixels(canvas)));
        });
    }
}
