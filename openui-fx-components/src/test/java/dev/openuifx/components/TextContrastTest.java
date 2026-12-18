package dev.openuifx.components;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.Themes;
import dev.openuifx.components.support.ComponentFonts;
import dev.openuifx.components.testdouble.FakeRenderContext;
import dev.openuifx.components.testdouble.FxTestSupport;
import javafx.geometry.Bounds;
import javafx.geometry.BoundingBox;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Text;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Renders every standard component, and a few programs that exercise their variants, in the light
 * and dark themes, and checks that each piece of visible text has a contrast of at least 3:1 against
 * what is painted behind it. The background is read from a snapshot taken with all text hidden, so
 * fills, borders, shapes and images behind the text all count.
 */
class TextContrastTest {

    private static final double MIN_CONTRAST = 3.0;
    private static final double WIDTH = 640;
    private static ComponentRegistry registry;

    /** Programs for variants the default samples do not reach. */
    private static final Map<String, String> PROGRAMS = new java.util.LinkedHashMap<>();

    static {
        PROGRAMS.put("MarkDownRenderer code fence", "root = MarkDownRenderer(\"```js\\nconst x = 1; // one\\nlet s = \\\"two\\\";\\n```\")");
        PROGRAMS.put("MarkDownRenderer bare fence", "root = MarkDownRenderer(\"```\\nplain code\\n```\")");
        PROGRAMS.put("MarkDownRenderer sunk", "root = MarkDownRenderer(\"# Title\\n\\n> quoted [link](https://example.com)\\n\\n1. one `code`\", \"sunk\")");
        PROGRAMS.put("MarkDownRenderer card", "root = MarkDownRenderer(\"## Sub\\n\\n```py\\nx = 1\\n```\", \"card\")");
        PROGRAMS.put("TextContent code fence", "root = TextContent(\"Intro\\n\\n```java\\nint x = 42;\\n```\\n\\n| a | b |\\n| - | - |\\n| 1 | 2 |\")");
        PROGRAMS.put("TextContent sizes", "root = Stack([TextContent(\"Small\", \"small\"), TextContent(\"Heavy\", \"small-heavy\"), TextContent(\"Large\", \"large-heavy\")])");
        for (String variant : List.of("info", "warning", "error", "success", "neutral")) {
            PROGRAMS.put("Callout " + variant, "root = Callout(\"" + variant + "\", \"Title\", \"**bold** `code` [open](https://example.com)\")");
        }
        for (String variant : List.of("neutral", "info", "warning", "success", "danger")) {
            PROGRAMS.put("TextCallout " + variant, "root = TextCallout(\"" + variant + "\", \"Title\", \"Plain description\")");
            PROGRAMS.put("Tag " + variant, "root = Tag(\"Label\", null, \"md\", \"" + variant + "\")");
        }
        for (String variant : List.of("primary", "secondary", "tertiary")) {
            PROGRAMS.put("Button " + variant, "root = Buttons([Button(\"Go\", null, \"" + variant + "\"), Button(\"Delete\", null, \""
                    + variant + "\", \"destructive\")])");
        }
        PROGRAMS.put("Card variants", "root = Stack([Card([TextContent(\"On card\", \"small\")], \"card\"), Card([TextContent(\"On sunk\", \"small\")], \"sunk\")])");
        PROGRAMS.put("Metric subtext", "root = Stack([BoldText(\"number\", \"$1,200\", \"+4.2%\", \"metric\"), Text(\"number\", \"88\", \"-3%\", \"metric\")])");
        PROGRAMS.put("Inline Markdown slots", "root = Stack([InlineHeader(\"**Cabins** left\", \"Book *soon* at [rates](https://example.com)\"), "
                + "EntityList([{left: \"**Fuel**\", right: \"`$40`\"}]), Text(\"text\", \"Plain **strong**\", \"with _care_\"), "
                + "BoldText(\"text\", \"Total `x`\", \"+4% ~~was~~\", \"metric\"), OptionCards(\"plan\", \"single\", [OptionCard(\"a\", \"**Pro** plan\", \"`$9` a month\")])])");
        PROGRAMS.put("Steps", "root = Steps([StepsItem(\"Install\", \"Run `gradle` then see [docs](https://example.com)\")])");
        PROGRAMS.put("ContextCard gray", "root = ContextCardBlock([ContextCardItem(\"1\", \"Summary\", \"Body **bold**\", \"gray\")])");
        PROGRAMS.put("Charts with titles", "root = Stack([BarChart([\"A\", \"B\"], [Series(\"Sales\", [3, 7])], \"grouped\", \"Region\", \"Units\"), "
                + "ScatterChart([ScatterSeries(\"S\", [Point(1, 2), Point(3, 4)])], \"X\", \"Y\")])");
    }

    @BeforeAll
    static void init() {
        FxTestSupport.ensureToolkit();
        ComponentFonts.ensureLoaded();
        registry = StandardComponents.createRegistry();
    }

    static Stream<Arguments> components() {
        return StandardComponents.ALL_COMPONENT_NAMES.stream()
                .filter(type -> !type.equals("Modal"))
                .flatMap(type -> Stream.of(Arguments.of(type, false), Arguments.of(type, true)));
    }

    static Stream<Arguments> programs() {
        return PROGRAMS.keySet().stream().flatMap(name -> Stream.of(Arguments.of(name, false), Arguments.of(name, true)));
    }

    @ParameterizedTest(name = "{0} dark={1}")
    @MethodSource("components")
    void standardComponentTextIsReadable(String type, boolean dark) {
        FxTestSupport.runOnFxAndWait(() -> {
            FakeRenderContext ctx = new FakeRenderContext(registry);
            ctx.theme = dark ? Themes.DARK : Themes.LIGHT;
            ctx.formScope = new FakeRenderContext.FakeFormScope("contrast");
            ctx.state.put("showToast", true);
            ctx.state.put("name", "Ada");
            Node content = ctx.render(StandardComponentsRenderTest.buildSampleNode(type));
            VBox view = new VBox(content);
            view.getStyleClass().addAll("openui-fx", "openui-root");
            if (dark) view.getStyleClass().addAll("dark", "openui-dark");
            var coreCss = OpenUIView.class.getResource("openui-fx.css");
            if (coreCss != null) view.getStylesheets().add(coreCss.toExternalForm());
            view.getStylesheets().add(StandardComponents.stylesheetUrl());
            assertReadable(type, view, dark);
        });
    }

    @ParameterizedTest(name = "{0} dark={1}")
    @MethodSource("programs")
    void programTextIsReadable(String name, boolean dark) {
        FxTestSupport.runOnFxAndWait(() -> {
            OpenUIView view = new OpenUIView(StandardLibrary.load(), registry);
            view.setDark(dark);
            view.setText(PROGRAMS.get(name));
            view.finish();
            view.flush();
            assertTrue(view.getErrors().isEmpty(), () -> name + ": " + view.getErrors());
            assertReadable(name, view, dark);
        });
    }

    private static void assertReadable(String name, Parent view, boolean dark) {
        StackPane root = new StackPane(view);
        Color bg = Color.web(dark ? "#141413" : "#F3F0E8");
        new Scene(root, WIDTH, 10, bg);
        root.applyCss();
        root.layout();
        double height = Math.min(1600, Math.max(120, root.prefHeight(WIDTH)));
        root.resize(WIDTH, height);
        root.applyCss();
        root.layout();

        List<Text> texts = new ArrayList<>();
        collectVisibleText(root, texts);
        assertFalse(texts.isEmpty() && !name.equals("Separator") && !name.equals("Icon") && !name.equals("IconButton") && !name.equals("Image")
                && !name.equals("ImageBlock") && !name.equals("Series") && !name.equals("Slice")
                && !name.equals("Point") && !name.equals("ScatterSeries"), name + " shows no text");

        Map<Text, Double> opacity = new IdentityHashMap<>();
        for (Text text : texts) {
            opacity.put(text, text.getOpacity());
            text.setOpacity(0);
        }
        SnapshotParameters params = new SnapshotParameters();
        params.setFill(bg);
        WritableImage image = root.snapshot(params, new WritableImage((int) WIDTH, (int) Math.ceil(height)));
        texts.forEach(text -> text.setOpacity(opacity.get(text)));

        List<String> failures = new ArrayList<>();
        int checked = 0;
        for (Text text : texts) {
            Color background = backgroundBehind(text, image);
            if (background == null) continue;
            Color ink = inkOver(text, background);
            if (ink == null) continue;
            checked++;
            double ratio = contrast(ink, background);
            if (ratio < MIN_CONTRAST) {
                failures.add(String.format("\"%s\" %s on %s = %.2f (classes %s, parent %s)", abbreviate(text.getText()),
                        hex(ink), hex(background), ratio, text.getStyleClass(), describe(text.getParent())));
            }
        }
        assertTrue(texts.isEmpty() || checked > 0, name + " has text, but none of it inside the snapshot");
        assertTrue(failures.isEmpty(), () -> name + (dark ? " (dark)" : " (light)") + " has text below "
                + MIN_CONTRAST + ":1\n  " + String.join("\n  ", failures));
    }

    private static void collectVisibleText(Node node, List<Text> out) {
        if (!node.isVisible() || node.getOpacity() == 0 || node.isDisabled()) return;
        if (node instanceof Text text) {
            if (!text.getText().isBlank() && text.getFill() instanceof Color) out.add(text);
            return;
        }
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) collectVisibleText(child, out);
        }
    }

    /** The most common colour in the text's box, read from a snapshot with all text hidden. */
    private static Color backgroundBehind(Text text, WritableImage image) {
        Bounds box = visibleBounds(text, image);
        if (box == null) return null;
        PixelReader reader = image.getPixelReader();
        Map<Integer, Integer> counts = new HashMap<>();
        int x0 = (int) Math.floor(box.getMinX());
        int y0 = (int) Math.floor(box.getMinY());
        int x1 = (int) Math.ceil(box.getMaxX());
        int y1 = (int) Math.ceil(box.getMaxY());
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) counts.merge(reader.getArgb(x, y), 1, Integer::sum);
        }
        int argb = counts.entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow().getKey();
        return Color.rgb((argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF);
    }

    /** The text's box in the scene, cut to every clip above it and to the image, or null when none of it shows. */
    private static Bounds visibleBounds(Text text, WritableImage image) {
        Bounds box = text.localToScene(text.getBoundsInLocal());
        double minX = Math.max(0, box.getMinX());
        double minY = Math.max(0, box.getMinY());
        double maxX = Math.min(image.getWidth(), box.getMaxX());
        double maxY = Math.min(image.getHeight(), box.getMaxY());
        for (Node n = text; n != null; n = n.getParent()) {
            if (n.getClip() != null) {
                Bounds clip = n.localToScene(n.getClip().getBoundsInParent());
                minX = Math.max(minX, clip.getMinX());
                minY = Math.max(minY, clip.getMinY());
                maxX = Math.min(maxX, clip.getMaxX());
                maxY = Math.min(maxY, clip.getMaxY());
            }
        }
        if (maxX - minX < 1 || maxY - minY < 1) return null;
        return new BoundingBox(minX, minY, maxX - minX, maxY - minY);
    }

    /** The text colour as drawn: its fill, faded by its own and its ancestors' opacity, over the background. */
    private static Color inkOver(Text text, Color background) {
        Color fill = (Color) text.getFill();
        double alpha = fill.getOpacity();
        for (Node n = text; n != null; n = n.getParent()) alpha *= n.getOpacity();
        if (alpha <= 0.02) return null;
        return new Color(
                fill.getRed() * alpha + background.getRed() * (1 - alpha),
                fill.getGreen() * alpha + background.getGreen() * (1 - alpha),
                fill.getBlue() * alpha + background.getBlue() * (1 - alpha), 1);
    }

    static double contrast(Color a, Color b) {
        double la = luminance(a);
        double lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static double luminance(Color c) {
        return 0.2126 * channel(c.getRed()) + 0.7152 * channel(c.getGreen()) + 0.0722 * channel(c.getBlue());
    }

    private static double channel(double v) {
        return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }

    private static String hex(Color c) {
        return String.format("#%02X%02X%02X", Math.round(c.getRed() * 255), Math.round(c.getGreen() * 255), Math.round(c.getBlue() * 255));
    }

    private static String abbreviate(String s) {
        String one = s.replace('\n', ' ');
        return one.length() > 30 ? one.substring(0, 30) + "…" : one;
    }

    private static String describe(Node node) {
        StringBuilder sb = new StringBuilder();
        for (Node n = node; n != null && sb.length() < 160; n = n.getParent()) {
            if (!n.getStyleClass().isEmpty()) sb.append(n.getStyleClass()).append(' ');
        }
        return sb.toString().trim();
    }
}
