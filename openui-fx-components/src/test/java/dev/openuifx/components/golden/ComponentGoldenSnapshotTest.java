package dev.openuifx.components.golden;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import dev.openuifx.components.support.ComponentFonts;
import dev.openuifx.components.testdouble.FxTestSupport;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Golden scene-graph and layout snapshot tests for all 82 standard OpenUI components (with prop
 * variants in light and dark mode) plus representative mid-stream states.
 *
 * <p>To regenerate all golden files after an intentional visual or structural change, run:
 * <pre>{@code
 * ./gradlew :openui-fx-components:test -Pmonocle --tests '*ComponentGoldenSnapshotTest' -PupdateGoldens
 * }</pre>
 */
class ComponentGoldenSnapshotTest {

    private static final double SCENE_WIDTH = 640.0;
    private static final double MAX_SCENE_HEIGHT = 4000.0;
    private static final String RESOURCE_ROOT = "/dev/openuifx/components/golden/";
    private static final Path SOURCE_GOLDEN_DIR = Path.of("src/test/resources/dev/openuifx/components/golden");
    private static final boolean UPDATE_GOLDENS = Boolean.getBoolean("openui.updateGoldens");

    private static Locale previousLocale;

    @BeforeAll
    static void setup() {
        previousLocale = Locale.getDefault();
        Locale.setDefault(Locale.US);
        FxTestSupport.ensureToolkit();
        ComponentFonts.ensureLoaded();
    }

    @AfterAll
    static void tearDown() {
        if (previousLocale != null) {
            Locale.setDefault(previousLocale);
        }
    }

    @Test
    void coversAll82StandardComponents() {
        Map<String, List<GoldenCatalog.Variant>> catalog = GoldenCatalog.components();
        Set<String> expected = new TreeSet<>(StandardComponents.ALL_COMPONENT_NAMES);
        Set<String> actual = new TreeSet<>(catalog.keySet());

        Set<String> missing = new TreeSet<>(expected);
        missing.removeAll(actual);
        Set<String> extra = new TreeSet<>(actual);
        extra.removeAll(expected);

        assertEquals(Set.of(), missing, "Standard components missing from GoldenCatalog");
        assertEquals(Set.of(), extra, "Unknown components in GoldenCatalog");
        assertEquals(82, catalog.size());

        for (Map.Entry<String, List<GoldenCatalog.Variant>> entry : catalog.entrySet()) {
            assertTrue(!entry.getValue().isEmpty(), entry.getKey() + " must define at least one variant");
            Set<String> variantNames = new LinkedHashSet<>();
            for (GoldenCatalog.Variant v : entry.getValue()) {
                assertTrue(variantNames.add(v.name()),
                        "Duplicate variant name '" + v.name() + "' for " + entry.getKey());
            }
        }
    }

    @TestFactory
    Stream<DynamicTest> standardComponentsMatchGoldenSnapshots() {
        return GoldenCatalog.components().entrySet().stream()
                .map(entry -> DynamicTest.dynamicTest(entry.getKey(), () -> {
                    String component = entry.getKey();
                    String actual = renderComponentDocument(component, entry.getValue());
                    assertOrUpdateGolden(component + ".golden.txt", actual);
                }));
    }

    @Test
    void midStreamStatesMatchGoldenSnapshots() throws IOException {
        String actual = renderMidStreamDocument(GoldenCatalog.midStreamScenarios());
        assertOrUpdateGolden("mid-stream.golden.txt", actual);
    }

    @Test
    void repeatedRunsAreByteForByteIdentical() {
        List<String> sampleComponents = List.of(
                "Card", "Table", "BarChart", "PieChart", "Form", "MarkDownRenderer",
                "Tabs", "Accordion", "Modal", "Slider", "CompositeCardBlock"
        );
        Map<String, List<GoldenCatalog.Variant>> catalog = GoldenCatalog.components();
        for (String component : sampleComponents) {
            List<GoldenCatalog.Variant> variants = catalog.get(component);
            assertNotNull(variants, component);
            String first = renderComponentDocument(component, variants);
            String second = renderComponentDocument(component, variants);
            assertEquals(first, second, "Two consecutive renders of " + component + " should be byte-for-byte identical");
        }
        String firstStream = renderMidStreamDocument(GoldenCatalog.midStreamScenarios());
        String secondStream = renderMidStreamDocument(GoldenCatalog.midStreamScenarios());
        assertEquals(firstStream, secondStream, "Two consecutive mid-stream renders should be byte-for-byte identical");
    }

    @Test
    void diffToleratesSmallFontDriftAndReportsClearErrors() {
        String expected = """
                === Demo / default [light] ===
                OpenUIView [.openui-fx, .openui-root] visible=true bounds=[0, 0, 640, 80]
                  Label [.label, .openui-card-title] text="Hello" visible=true bounds=[16, 16, 120, 20]
                """;
        String smallFontDrift = """
                === Demo / default [light] ===
                OpenUIView [.openui-fx, .openui-root] visible=true bounds=[0, 0, 640, 83]
                  Label [.label, .openui-card-title] text="Hello" visible=true bounds=[16, 17, 124, 22]
                """;
        assertTrue(SceneSnapshot.diff("Demo.golden.txt", expected, smallFontDrift).isEmpty(),
                "Small cross-OS font metric drift should stay within tolerance");

        String collapsed = """
                === Demo / default [light] ===
                OpenUIView [.openui-fx, .openui-root] visible=true bounds=[0, 0, 640, 80]
                  Label [.label, .openui-card-title] text="Hello" visible=true bounds=[16, 16, 0, 20]
                """;
        Optional<String> collapsedDiff = SceneSnapshot.diff("Demo.golden.txt", expected, collapsed);
        assertTrue(collapsedDiff.isPresent(), "Collapsed width must fail");
        assertTrue(collapsedDiff.get().contains("collapsed to 0"));
        assertTrue(collapsedDiff.get().contains("-PupdateGoldens"));

        String wrongClass = """
                === Demo / default [light] ===
                OpenUIView [.openui-fx, .openui-root] visible=true bounds=[0, 0, 640, 80]
                  Label [.label, .openui-card-subtitle] text="Hello" visible=true bounds=[16, 16, 120, 20]
                """;
        Optional<String> classDiff = SceneSnapshot.diff("Demo.golden.txt", expected, wrongClass);
        assertTrue(classDiff.isPresent(), "Style class change must fail");
        assertTrue(classDiff.get().contains("structure/properties differ"));
    }

    private static String renderComponentDocument(String component, List<GoldenCatalog.Variant> variants) {
        StringBuilder doc = new StringBuilder();
        for (GoldenCatalog.Variant variant : variants) {
            for (boolean dark : new boolean[]{false, true}) {
                String mode = dark ? "dark" : "light";
                String snapshot = renderComplete(component + "/" + variant.name() + " [" + mode + "]",
                        variant.source(), dark);
                doc.append("=== ").append(component).append(" / ").append(variant.name())
                        .append(" [").append(mode).append("] ===\n")
                        .append(snapshot)
                        .append('\n');
            }
        }
        return doc.toString();
    }

    private static String renderMidStreamDocument(List<GoldenCatalog.StreamScenario> scenarios) {
        StringBuilder doc = new StringBuilder();
        for (GoldenCatalog.StreamScenario scenario : scenarios) {
            for (boolean dark : new boolean[]{false, true}) {
                String mode = dark ? "dark" : "light";
                String snapshot = renderMidStream(scenario, dark);
                doc.append("=== mid-stream / ").append(scenario.name())
                        .append(" [").append(mode).append("] ===\n")
                        .append(snapshot)
                        .append('\n');
            }
        }
        return doc.toString();
    }

    private static String renderComplete(String label, String source, boolean dark) {
        AtomicReference<String> out = new AtomicReference<>();
        FxTestSupport.runOnFxAndWait(() -> {
            OpenUIView view = newView(dark);
            StackPane host = new StackPane(view);
            host.setAlignment(Pos.TOP_LEFT);
            Scene scene = new Scene(host, SCENE_WIDTH, 10);
            scene.getStylesheets().add(StandardComponents.stylesheetUrl());
            try {
                view.push(source);
                view.finish();
                view.flush();
                layout(host);
                assertTrue(view.getErrors().isEmpty(),
                        () -> label + " produced OpenUI errors: " + view.getErrors());
                out.set(SceneSnapshot.serialize(view));
            } finally {
                host.getChildren().clear();
            }
        });
        return out.get();
    }

    @SuppressWarnings("deprecation") // Keep covering the legacy pending-slot option.
    private static String renderMidStream(GoldenCatalog.StreamScenario scenario, boolean dark) {
        AtomicReference<String> out = new AtomicReference<>();
        FxTestSupport.runOnFxAndWait(() -> {
            OpenUIView view = newView(dark);
            if (scenario.holdPendingSlots()) {
                view.setHoldPendingSlots(true);
            }
            StackPane host = new StackPane(view);
            host.setAlignment(Pos.TOP_LEFT);
            Scene scene = new Scene(host, SCENE_WIDTH, 10);
            scene.getStylesheets().add(StandardComponents.stylesheetUrl());
            try {
                for (String chunk : scenario.chunks()) {
                    view.push(chunk);
                    view.flush();
                    layout(host);
                }
                assertTrue(view.isStreaming(),
                        () -> "Mid-stream scenario " + scenario.name() + " should still be streaming");
                out.set(SceneSnapshot.serialize(view));
            } finally {
                host.getChildren().clear();
            }
        });
        return out.get();
    }

    private static OpenUIView newView(boolean dark) {
        OpenUIView view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        view.setDark(dark);
        view.setUrlPolicy(url -> url.startsWith("data:") || url.startsWith("file:")
                || url.startsWith("jar:") || url.startsWith("https:"));
        view.addUrlOpener(url -> {});
        return view;
    }

    private static void layout(StackPane host) {
        for (int pass = 0; pass < 3; pass++) {
            host.applyCss();
            host.layout();
            double prefH = Math.ceil(host.prefHeight(SCENE_WIDTH));
            double h = Math.max(1.0, Math.min(MAX_SCENE_HEIGHT, Double.isFinite(prefH) ? prefH : 1.0));
            if (Math.abs(host.getHeight() - h) < 0.5 && pass > 0) break;
            host.resize(SCENE_WIDTH, h);
        }
        host.applyCss();
        host.layout();
    }

    private static void assertOrUpdateGolden(String fileName, String actual) throws IOException {
        if (UPDATE_GOLDENS) {
            Files.createDirectories(SOURCE_GOLDEN_DIR);
            Files.writeString(SOURCE_GOLDEN_DIR.resolve(fileName), actual, StandardCharsets.UTF_8);
            return;
        }
        String resourcePath = RESOURCE_ROOT + fileName;
        String expected;
        try (InputStream in = ComponentGoldenSnapshotTest.class.getResourceAsStream(resourcePath)) {
            if (in == null) {
                fail("Missing golden snapshot resource " + resourcePath + ".\n"
                        + "Generate it with:\n"
                        + "  ./gradlew :openui-fx-components:test -Pmonocle --tests '*ComponentGoldenSnapshotTest' -PupdateGoldens");
                return;
            }
            expected = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        Optional<String> diff = SceneSnapshot.diff(fileName, expected, actual);
        if (diff.isPresent()) {
            fail(diff.get());
        }
    }
}
