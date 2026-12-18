package dev.openuifx.components.charts;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import dev.openuifx.components.support.ComponentFonts;
import dev.openuifx.components.testdouble.FxTestSupport;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.chart.Axis;
import javafx.scene.chart.NumberAxis;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.text.Text;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Axis spacing and chart layout, checked on headless renders. Each render is also written to
 * {@code build/chart-layout/} to look at.
 */
class ChartLayoutTest {

    private static final Path OUT = Path.of("build/chart-layout");
    private static final double WIDTH = 560;

    /** Programs for the renders, by file name. */
    static final Map<String, String> PROGRAMS = new java.util.LinkedHashMap<>();

    static {
        PROGRAMS.put("hbar", "root = HorizontalBarChart([\"North\", \"South\", \"East\", \"West\"], "
                + "[Series(\"Tickets\", [3, 8, 5.5, 1])])");
        PROGRAMS.put("bar", "root = BarChart([\"Q1\", \"Q2\", \"Q3\", \"Q4\"], [Series(\"Revenue\", [120, 180, 150, 240])], "
                + "\"grouped\", \"Quarter\", \"Revenue\")");
        PROGRAMS.put("line", "root = LineChart([\"Mon\", \"Tue\", \"Wed\", \"Thu\", \"Fri\"], "
                + "[Series(\"Latency\", [0.12, 0.31, 0.27, 0.44, 0.38])], \"linear\", \"Day\", \"Seconds\")");
        PROGRAMS.put("scatter", "root = ScatterChart([ScatterSeries(\"Runs\", [Point(12, 340), Point(30, 1250), Point(45, 980), "
                + "Point(60, 1720)])], \"Batch size\", \"Throughput\")");
        PROGRAMS.put("scatter-docs", "root = Stack([ScatterChart([ScatterSeries(\"Noon\", [Point(100, 19), Point(260, 18), "
                + "Point(310, 15), Point(570, 14), Point(660, 10), Point(830, 9)])], \"Elevation (m)\", \"Temperature (°C)\")])");
        PROGRAMS.put("scatter-gallery", "root = Stack([ScatterChart([series],\n  \"Elevation (m)\", \"Temperature (°C)\"\n)])\n"
                + "series = ScatterSeries(\"Noon\", [\n  Point(100, 19), Point(260, 18),\n  Point(310, 15), Point(570, 14),\n"
                + "  Point(660, 10), Point(830, 9)\n])");
        // Before the fix, JavaFX measured these labels with a stale tick spacing and the Y title overlapped "-2.5".
        PROGRAMS.put("scatter-negative", "root = ScatterChart([ScatterSeries(\"S\", [Point(1, -5), Point(2, 3), Point(3, 12)])], "
                + "\"X axis\", \"Temperature (°C)\")");
        PROGRAMS.put("radar4", "root = Stack([RadarChart([\"Speed\", \"Reliability\", \"UX\", \"Cost\"], "
                + "[Series(\"Requests\", [120, 180, 150, 240])]), TextContent(\"Below the chart\")])");
        PROGRAMS.put("radar", "root = Stack([RadarChart([\"Speed\", \"Reliability\", \"UX\", \"Cost\", \"Support\"], "
                + "[Series(\"Ours\", [8, 9, 7, 6, 8]), Series(\"Theirs\", [6, 7, 8, 7, 5])]), TextContent(\"Below the chart\")])");
    }

    @BeforeAll
    static void init() throws Exception {
        FxTestSupport.ensureToolkit();
        ComponentFonts.ensureLoaded();
        Files.createDirectories(OUT);
    }

    @Test
    void writesRenders() {
        FxTestSupport.runOnFxAndWait(() -> {
            for (String name : PROGRAMS.keySet()) {
                for (boolean dark : List.of(false, true)) render(name, dark);
            }
        });
    }

    /** d3, which react-ui's charts use, spaces ticks by 1, 2 or 5 times a power of ten. */
    @Test
    void ticksAreSpacedByOneTwoOrFiveTimesAPowerOfTen() {
        FxTestSupport.runOnFxAndWait(() -> {
            for (String name : List.of("hbar", "bar", "line", "scatter", "scatter-docs", "scatter-negative")) {
                OpenUIView view = render(name, false);
                for (Node node : view.lookupAll(".axis")) {
                    if (!(node instanceof NumberAxis axis)) continue;
                    double step = axis.getTickUnit();
                    double mantissa = step / Math.pow(10, Math.floor(Math.log10(step)));
                    assertTrue(near(mantissa, 1) || near(mantissa, 2) || near(mantissa, 5),
                            name + " " + axis.getSide() + " steps by " + step);
                    long shown = axis.getTickMarks().stream().filter(Axis.TickMark::isTextVisible).count();
                    assertTrue(shown >= 3 && shown <= 11, name + " " + axis.getSide() + " shows " + shown + " ticks");
                    assertEquals(0, Math.IEEEremainder(axis.getLowerBound(), step), step * 1e-9, name + " starts on a tick");
                    assertEquals(0, Math.IEEEremainder(axis.getUpperBound(), step), step * 1e-9, name + " ends on a tick");
                }
            }
            NumberAxis hbar = (NumberAxis) render("hbar", false).lookupAll(".axis").stream()
                    .filter(NumberAxis.class::isInstance).findFirst().orElseThrow();
            assertEquals(0, hbar.getLowerBound());
            assertTrue(hbar.getUpperBound() >= 8 && hbar.getUpperBound() <= 10, "upper bound " + hbar.getUpperBound());
        });
    }

    @Test
    void axisTitlesClearTheirTickLabels() {
        FxTestSupport.runOnFxAndWait(() -> {
            for (String name : List.of("bar", "line", "scatter", "scatter-docs", "scatter-negative")) {
                OpenUIView view = render(name, false);
                for (Node node : view.lookupAll(".axis")) {
                    Axis<?> axis = (Axis<?>) node;
                    Node title = axis.lookup(".axis-label");
                    if (title == null || !title.isVisible() || axis.getLabel() == null) continue;
                    Bounds titleBox = title.localToScene(title.getBoundsInLocal());
                    for (Node label : axis.getChildrenUnmodifiable()) {
                        if (!(label instanceof Text text) || !text.isVisible() || text.getText().isEmpty()) continue;
                        Bounds box = text.localToScene(text.getBoundsInLocal());
                        assertFalse(box.intersects(titleBox), name + " " + axis.getSide() + " title "
                                + axis.getLabel() + " " + titleBox + " overlaps tick label " + text.getText() + " " + box);
                    }
                }
            }
        });
    }

    /**
     * The same at other sizes, with a chart host that resizes the chart after its first layout as
     * a window or a split pane does: the vertical title keeps clear of the tick labels.
     */
    @Test
    void axisTitlesClearTheirTickLabelsAtEverySize() {
        FxTestSupport.runOnFxAndWait(() -> {
            List<String> overlaps = new java.util.ArrayList<>();
            for (String name : List.of("bar", "line", "scatter", "scatter-docs", "scatter-gallery", "scatter-negative")) {
                for (double width : new double[]{320, 440, 560, 720}) {
                    for (double height : new double[]{0, 180, 260, 400}) {
                        OpenUIView view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
                        new Scene(view, width, 10);
                        String program = PROGRAMS.get(name);
                        // Streamed, so the axis lays out labels for the data so far before the last points.
                        for (int end = 1; end < program.length(); end++) {
                            view.setText(program.substring(0, end));
                            view.flush();
                            view.applyCss();
                            view.resize(width, height == 0 ? Math.ceil(view.prefHeight(width)) : height);
                            view.layout();
                        }
                        view.setText(program);
                        view.finish();
                        view.flush();
                        view.applyCss();
                        view.layout();
                        view.resize(width, height == 0 ? Math.ceil(view.prefHeight(width)) : height);
                        view.layout();
                        view.layout();
                        String overlap = titleOverlap(view, 2);
                        if (overlap != null) overlaps.add(name + " " + width + "x" + height + ": " + overlap);
                    }
                }
            }
            assertTrue(overlaps.isEmpty(), String.join("\n", overlaps));
        });
    }

    /** The first tick label closer than {@code gap} to the title text of a vertical axis, or null. */
    private static String titleOverlap(OpenUIView view, double gap) {
        for (Node node : view.lookupAll(".axis")) {
            Axis<?> axis = (Axis<?>) node;
            Node title = axis.lookup(".axis-label");
            if (title == null || !title.isVisible() || axis.getLabel() == null || !axis.getSide().isVertical()) continue;
            // The glyphs, not the label's padded box, which the tick labels may touch.
            Node glyphs = title.lookup(".text");
            Bounds t = glyphs.localToScene(glyphs.getBoundsInLocal());
            Bounds titleBox = new javafx.geometry.BoundingBox(t.getMinX() - gap, t.getMinY() - gap,
                    t.getWidth() + 2 * gap, t.getHeight() + 2 * gap);
            for (Node label : axis.getChildrenUnmodifiable()) {
                if (!(label instanceof Text text) || !text.isVisible() || text.getText().isEmpty()) continue;
                Bounds box = text.localToScene(text.getBoundsInLocal());
                if (box.intersects(titleBox)) return axis.getSide() + " title " + t + " and tick label " + text.getText() + " " + box;
            }
        }
        return null;
    }

    /** Between the web's lowest label and the legend there is only the usual gap, for 4 and 5 axes. */
    @Test
    void radarChartLeavesNoBlankBandBelowItsPlot() {
        FxTestSupport.runOnFxAndWait(() -> {
            for (String name : List.of("radar", "radar4")) {
                OpenUIView view = render(name, false);
                Region box = (Region) view.lookup(".openui-chart-container");
                Node legend = box.lookup(".openui-chart-legend");
                assertNotNull(legend, name);
                Bounds plot = box.localToScene(box.getLayoutBounds());
                double legendTop = legend.localToScene(legend.getLayoutBounds()).getMinY();
                WritableImage image = snapshot(view);
                PixelReader reader = image.getPixelReader();
                Color bg = reader.getColor(1, (int) plot.getMinY() + 1);
                int lastInk = -1;
                for (int y = (int) plot.getMinY(); y < (int) legendTop; y++) {
                    for (int x = (int) plot.getMinX(); x < (int) plot.getMaxX(); x++) {
                        if (!reader.getColor(x, y).equals(bg)) {
                            lastInk = y;
                            break;
                        }
                    }
                }
                assertTrue(lastInk > 0, name);
                double blank = legendTop - lastInk;
                assertTrue(blank <= 24, name + ": " + blank + " px of blank between the web and its legend");
            }
        });
    }

    private static boolean near(double a, double b) {
        return Math.abs(a - b) < 1e-6;
    }

    private static OpenUIView render(String name, boolean dark) {
        OpenUIView view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        view.setDark(dark);
        new Scene(view, WIDTH, 10);
        view.setText(PROGRAMS.get(name));
        view.finish();
        view.flush();
        // As the docs gallery renders: two layout passes, then sized to the preferred height.
        view.applyCss();
        view.layout();
        view.applyCss();
        view.layout();
        double height = Math.ceil(view.prefHeight(WIDTH));
        view.resize(WIDTH, height);
        view.layout();
        try {
            WritableImage image = snapshot(view);
            javax.imageio.ImageIO.write(toBuffered(image), "png",
                    OUT.resolve(name + (dark ? "-dark" : "-light") + ".png").toFile());
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        return view;
    }

    private static java.awt.image.BufferedImage toBuffered(WritableImage image) {
        int w = (int) image.getWidth();
        int h = (int) image.getHeight();
        var out = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        PixelReader reader = image.getPixelReader();
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) out.setRGB(x, y, reader.getArgb(x, y));
        return out;
    }

    private static WritableImage snapshot(OpenUIView view) {
        SnapshotParameters params = new SnapshotParameters();
        params.setFill(Color.TRANSPARENT);
        return view.snapshot(params, new WritableImage((int) WIDTH, (int) Math.ceil(view.getHeight())));
    }
}
