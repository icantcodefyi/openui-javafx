package dev.openuifx.components;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.testdouble.FxTestSupport;
import javafx.scene.image.WritableImage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Images start loading while the reply streams, as soon as their URL string has settled, once,
 * and never with a URL the stream could still extend.
 */
class StreamingImageLoadTest {

    private static ComponentRegistry registry;

    @BeforeAll
    static void setup() {
        FxTestSupport.ensureToolkit();
        registry = StandardComponents.createRegistry();
    }

    /** A request the fake loader saw, and how much of the program had been pushed by then. */
    private record Load(String url, int pushed) {}

    private static final String TAIL = "TextContent(\"More text keeps streaming after the image, long enough to see it.\")";

    @Test
    void imageLoadsMidStreamOnceWithItsWholeUrl() {
        String url = "https://example.com/photos/ridge.png";
        String program = "root = Stack([Image(\"West ridge\", \"" + url + "\"), " + TAIL + "])";
        List<Load> loads = stream(program, false);
        assertEquals(List.of(url), urls(loads), "requested once, whole");
        int quote = program.indexOf(url) + url.length() + 1;
        assertTrue(loads.get(0).pushed() < program.length(), "starts before finish");
        assertTrue(loads.get(0).pushed() <= quote + 1, "starts once the argument ends: " + loads.get(0).pushed());
    }

    @Test
    void imageBlockAndGalleryLoadMidStream() {
        String block = "root = Stack([ImageBlock(\"https://example.com/b.png\", \"Block\"), " + TAIL + "])";
        List<Load> loads = stream(block, false);
        assertEquals(List.of("https://example.com/b.png"), urls(loads));
        assertTrue(loads.get(0).pushed() < block.indexOf(TAIL));

        String gallery = "root = Stack([ImageGallery([{src: \"https://example.com/1.png\", alt: \"One\"}, "
                + "{src: \"https://example.com/2.png\", alt: \"Two\", details: \"Second\"}]), " + TAIL + "])";
        loads = stream(gallery, false);
        assertEquals(List.of("https://example.com/1.png", "https://example.com/2.png"), urls(loads));
        assertTrue(loads.get(0).pushed() < gallery.indexOf("{src: \"https://example.com/2"), "first tile before the second arrives");
        assertTrue(loads.get(1).pushed() < gallery.indexOf(TAIL));
    }

    @Test
    void aJoinedOrReferencedUrlWaitsForItsLastPart() {
        for (boolean unsettled : new boolean[] {false, true}) {
            for (var entry : Map.of(
                    "root = Stack([Image(\"a\", \"https://example.com/\" + \"img/a.png\"), " + TAIL + "])",
                    "https://example.com/img/a.png",
                    "root = Stack([Image(\"a\", \"https://cdn.example.com/\" + name), " + TAIL + "])\nname = \"cat.png\"\nnote = \"done\"",
                    "https://cdn.example.com/cat.png",
                    "root = Stack([Image(\"a\", src), " + TAIL + "])\nsrc = \"https://example.com/direct.png\"\nnote = \"done\"",
                    "https://example.com/direct.png",
                    "$u = \"https://example.com/state.png\"\nroot = Stack([Image(\"a\", $u), " + TAIL + "])",
                    "https://example.com/state.png").entrySet()) {
                List<Load> loads = stream(entry.getKey(), unsettled);
                assertEquals(List.of(entry.getValue()), urls(loads), entry.getKey() + " unsettled=" + unsettled);
            }
        }
    }

    @Test
    void theSameUrlLaterInTheStreamIsNotRequestedAgain() {
        String url = "https://example.com/a.png";
        String program = "root = Stack([Image(\"a\", \"" + url + "\"), " + TAIL + ", Image(\"b\", \"" + url + "\")])";
        List<Load> loads = stream(program, false);
        assertEquals(List.of(url), urls(loads));
    }

    @Test
    void unchangedImagesDoNoWorkOnLaterPushes() {
        FxTestSupport.runOnFxAndWait(() -> {
            List<String> attempted = new ArrayList<>();
            ComponentSupport.clearImageCache();
            ComponentSupport.setImageLoader(url -> {
                attempted.add(url);
                return new WritableImage(8, 8);
            });
            try {
                OpenUIView view = new OpenUIView(StandardLibrary.load(), registry);
                view.push("root = Stack([Image(\"a\", \"https://example.com/a.png\"), TextContent(\"x");
                view.flush();
                var frame = view.lookup(".openui-image-frame");
                assertEquals(List.of("https://example.com/a.png"), attempted);
                // The frame that requested the image visits it once more, then it is skipped.
                view.push("y");
                view.flush();
                Object rendered = frame.getProperties().get(dev.openuifx.api.FxComponent.RENDERED);
                for (char c : "z more text".toCharArray()) {
                    view.push(String.valueOf(c));
                    view.flush();
                }
                view.push("\")])");
                view.flush();
                assertEquals(rendered, frame.getProperties().get(dev.openuifx.api.FxComponent.RENDERED),
                        "the image is skipped while other text streams");
                view.finish();
                view.flush();
                assertSame(frame, view.lookup(".openui-image-frame"));
                assertEquals(List.of("https://example.com/a.png"), attempted);
            } finally {
                ComponentSupport.setImageLoader(null);
                ComponentSupport.clearImageCache();
            }
        });
    }

    @Test
    void randomChunksNeverRequestAPartialUrl() {
        List<String> programs = List.of(
                "root = Stack([Image(\"a\", \"https://example.com/a.png\"), " + TAIL + "])",
                "root = Stack([Image(\"a\", \"https://example.com/\" + \"b.png\" + \"?v=2\"), " + TAIL + "])",
                "root = Stack([Image(\"a\", 'https://example.com/single.png'), " + TAIL + "])",
                "root = Stack([Image(\"a\", \"https:\\/\\/example.com\\/escaped.png\"), " + TAIL + "])",
                "root = Stack([Image(\"a\", base + \"c.png\"), " + TAIL + "])\nbase = \"https://example.com/\"\nx = 1",
                "root = Stack([Image(\"a\", \"https://example.com/\" + file), " + TAIL + "])\nfile = \"d.png\"\nx = 1",
                "$big = true\nroot = Stack([Image(\"a\", $big ? \"https://example.com/big.png\" : \"https://example.com/small.png\"), " + TAIL + "])",
                "root = Stack([Image(\"a\", \"https://example.com/e.png\" // a comment\n + \"?x=1\"), " + TAIL + "])",
                "root = Stack([gallery, " + TAIL + "])\ngallery = ImageGallery(items)\nitems = [{src: \"https://example.com/g1.png\"}, {src: \"https://example.com/\" + \"g2.png\"}]",
                "root = Stack([ImageBlock(@First([\"https://example.com/f.png\", \"https://example.com/other.png\"]), \"f\"), " + TAIL + "])",
                "root = Stack([ListBlock([ListItem(\"t\", \"s\", {src: \"https://example.com/li.png\", alt: \"li\"})], \"image\"), " + TAIL + "])",
                "root = Stack([ImageText(\"https://example.com/it.png\", \"alt\", \"title\"), " + TAIL + "])");
        for (String program : programs) {
            List<String> finished = urls(stream(program, false, new int[] {program.length()}));
            assertFalse(finished.isEmpty(), program);
            for (int seed = 0; seed < 12; seed++) {
                var random = new java.util.Random(seed);
                List<Integer> cuts = new ArrayList<>();
                for (int at = 0; at < program.length(); ) {
                    at = Math.min(program.length(), at + 1 + random.nextInt(seed < 6 ? 3 : 12));
                    cuts.add(at);
                }
                for (boolean unsettled : new boolean[] {false, true}) {
                    List<String> seen = urls(stream(program, unsettled, cuts.stream().mapToInt(Integer::intValue).toArray()));
                    assertEquals(seen.stream().distinct().toList(), seen, "once: " + program);
                    assertTrue(finished.containsAll(seen), "whole URLs only: " + seen + " in " + program);
                }
            }
        }
    }

    private static List<String> urls(List<Load> loads) {
        return loads.stream().map(Load::url).toList();
    }

    /** Streams {@code program} one character a frame and returns every request the loader saw. */
    private static List<Load> stream(String program, boolean unsettled) {
        int[] cuts = new int[program.length()];
        for (int i = 0; i < cuts.length; i++) cuts[i] = i + 1;
        return stream(program, unsettled, cuts);
    }

    /** Streams {@code program} in chunks ending at {@code cuts}, a frame each, and returns every request. */
    private static List<Load> stream(String program, boolean unsettled, int[] cuts) {
        List<Load> loads = new ArrayList<>();
        FxTestSupport.runOnFxAndWait(() -> {
            int[] pushed = {0};
            ComponentSupport.clearImageCache();
            ComponentSupport.setImageLoader(url -> {
                loads.add(new Load(url, pushed[0]));
                return new WritableImage(8, 8);
            });
            try {
                OpenUIView view = new OpenUIView(StandardLibrary.load(), registry);
                view.setShowUnsettledValues(unsettled);
                int from = 0;
                for (int cut : cuts) {
                    pushed[0] = cut;
                    view.push(program.substring(from, cut));
                    view.flush();
                    from = cut;
                }
                view.finish();
                view.flush();
                assertFalse(view.isIncomplete(), program);
            } finally {
                ComponentSupport.setImageLoader(null);
                ComponentSupport.clearImageCache();
            }
        });
        return loads;
    }
}
