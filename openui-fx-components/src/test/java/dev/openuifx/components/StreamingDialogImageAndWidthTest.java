package dev.openuifx.components;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.components.support.BoundedDialog;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.testdouble.FxTestSupport;
import javafx.geometry.Bounds;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Modality;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Dialogs that outgrow the screen, image URLs cut off by the end of a stream, and wide tables. */
class StreamingDialogImageAndWidthTest {

    private static ComponentRegistry registry;

    @BeforeAll
    static void setup() {
        FxTestSupport.ensureToolkit();
        registry = StandardComponents.createRegistry();
    }

    private static final String MODAL = "$open = true\nroot = Stack([Modal(\"M\",$open,[Input(\"b\")])])";
    private static final String CONCAT = "root = Image(\"a\",\"https://example.org/b\" + \"";
    private static final String SAME = "root = Stack([Image(\"a\",\"https://example.org/a\"),TextContent(\"https://example.org/a";

    private static void pushCharacters(OpenUIView view, String source) {
        for (int i = 0; i < source.length(); i++) {
            view.push(source.substring(i, i + 1));
            view.flush();
        }
    }

    @Test
    void finishMakesPreviewModalAndPreservesEditing() {
        onFx(() -> {
            Fixture fixture = open();
            try {
                pushCharacters(fixture.view, MODAL);
                Stage preview = newStage(fixture.before);
                assertEquals(Modality.NONE, preview.getModality());
                TextField field = all(preview.getScene().getRoot(), TextField.class).get(0);
                field.requestFocus();
                field.setText("typing");
                field.selectRange(5, 2);
                fixture.view.finish();
                fixture.view.flush();
                Stage dialog = newStage(fixture.before);
                assertEquals(Modality.WINDOW_MODAL, dialog.getModality());
                assertSame(fixture.host, dialog.getOwner());
                assertFalse(preview.isShowing());
                assertSame(field, dialog.getScene().getFocusOwner());
                assertEquals("typing", field.getText());
                assertEquals(5, field.getAnchor());
                assertEquals(2, field.getCaretPosition());
            } finally {
                close(fixture);
            }
        });
    }

    /** Moving the dialog to its modal stage at finish is no blur: a number cell keeps the text being typed. */
    @Test
    void finishKeepsNumberCellTextInModal() {
        onFx(() -> {
            Fixture fixture = open();
            try {
                pushCharacters(fixture.view, "$open = true\nroot = Stack([Modal(\"M\",$open,[EditableTable(\"t\","
                        + "[{type: \"number\", key: \"n\", header: \"N\"}],[{id: \"r1\", values: [0]}])])])");
                Stage preview = newStage(fixture.before);
                TextField cell = all(preview.getScene().getRoot(), TextField.class).stream()
                        .filter(f -> f.getStyleClass().contains("openui-inline-number")).findFirst().orElseThrow();
                cell.requestFocus();
                cell.setText(" 12.5");
                fixture.view.finish();
                fixture.view.flush();
                Stage dialog = newStage(fixture.before);
                assertEquals(Modality.WINDOW_MODAL, dialog.getModality());
                assertSame(cell, dialog.getScene().getFocusOwner());
                assertEquals(" 12.5", cell.getText());
            } finally {
                close(fixture);
            }
        });
    }

    @Test
    void onlyTheUnfinishedExpressionSuppressesAnImage() {
        withLoader(loads -> {
            Result partial = render(CONCAT, true, loads);
            assertTrue(partial.incomplete());
            assertEquals(List.of(), partial.loads());
            assertEquals(List.of("https://example.org/a"), render(SAME, true, loads).loads());
            assertEquals(List.of("https://example.org/b"), render(CONCAT + "\")", true, loads).loads());
        });
    }

    @Test
    void emptyLayoutOptionsAndClosedModalsAreNotContent() {
        withLoader(loads -> {
            for (String source : List.of("root = Stack([missing],\"row\")",
                    "root = Stack([Modal(\"M\",false,[Input(\"b\")])])",
                    MODAL.replace("true", "false"))) {
                assertFalse(render(source, true, loads).content(), source);
                assertFalse(render(source, false, loads).content(), source);
            }
            assertTrue(render(MODAL, true, loads).content());
        });
    }

    @Test
    void finishedStreamsMatchBatchOnShownStages() {
        withLoader(loads -> {
            for (String source : List.of(MODAL, MODAL.replace("true", "false"), CONCAT, SAME,
                    "root = Image(\"a\",\"https://example.org/a\")",
                    "root = Stack([Button(\"Go\"),Chips(\"sky\",\"multiple\",[ChipItem(\"fog\",\"Fog\",null,true),ChipItem(\"sun\",\"Sun\")],null,[\"sun\"])])",
                    "$show = false\nroot = Callout(\"info\",\"Note\",\"Details\",$show)",
                    "root = Tabs([TabItem(\"a\",\"First\",[Input(\"one\")]),TabItem(\"b\",\"Second\",[Button(\"Next\")])])",
                    "$note = \"hello\"\nroot = Form(\"ops\",Buttons([]),[FormControl(\"Note\",Input(\"note\",\"Note\",\"text\",{},$note))])")) {
                assertEquals(render(source, false, loads), render(source, true, loads), source);
            }
        });
    }

    private record Result(boolean content, boolean incomplete, List<String> windows, List<String> loads) {}

    private static Result render(String source, boolean stream, List<String> loads) {
        Fixture fixture = open();
        try {
            ComponentSupport.clearImageCache();
            loads.clear();
            if (stream) {
                pushCharacters(fixture.view, source);
                List<String> early = List.copyOf(loads);
                fixture.view.finish();
                fixture.view.flush();
                // What loaded while streaming is what the finished view loads, each URL once.
                assertTrue(loads.equals(early) || early.isEmpty(), source + " " + early + " " + loads);
            } else fixture.view.setText(source);
            fixture.view.flush();
            List<String> windows = new ArrayList<>();
            for (Window window : Window.getWindows()) {
                if (!(window instanceof Stage stage) || !stage.isShowing()
                        || stage != fixture.host && fixture.before.contains(stage)) continue;
                Parent root = stage.getScene().getRoot();
                root.applyCss();
                root.layout();
                windows.add(stage.getTitle() + "/" + stage.getModality() + "/" + (stage.getOwner() == fixture.host));
                for (Node node : all(root, Node.class)) {
                    var styles = node.getStyleClass();
                    if (node instanceof Button || node instanceof TextField || styles.contains("openui-chip")
                            || styles.contains("openui-callout") || styles.contains("openui-tab-trigger")) {
                        String text = node instanceof TextField f ? f.getText() : node instanceof Button b ? b.getText() : "";
                        windows.add(node.getClass().getSimpleName() + "/" + text + "/" + node.isDisabled()
                                + "/" + node.isVisible() + "/" + styles.contains("openui-tab-trigger-active")
                                + "/" + styles.contains("openui-chip-selected"));
                    }
                }
            }
            return new Result(fixture.view.hasContent(), fixture.view.isIncomplete(), windows, List.copyOf(loads));
        } finally {
            close(fixture);
        }
    }

    @Test
    @Tag("windowGeometry")
    void streamedModalGrowsToTheScreenThenScrollsAndTabReachesEveryField() {
        assumeReliableWindowGeometry();
        var fixture = open();
        try {
            onFx(() -> {
                fixture.view.push("""
                        $open = true
                        root = Stack([ Modal("Title", $open, [Input("first"), tail]) ])
                        """);
                fixture.view.flush();
                fixture.dialog = newStage(fixture.before);
            });
            settle(fixture);
            double initial = read(() -> fixture.dialog.getHeight());
            TextField first = read(() -> {
                TextField field = all(fixture.root(), TextField.class).get(0);
                field.setText("typed by the user");
                return field;
            });

            Rectangle2D screen = read(() -> Screen.getPrimary().getVisualBounds());
            double limit = screen.getHeight() - 2 * BoundedDialog.SCREEN_MARGIN;
            int count = Math.max(35, (int) (screen.getHeight() / 30));
            onFx(() -> {
                fixture.view.push("tail = Stack([Input(\"i0\"), Input(\"i1\")");
                fixture.view.flush();
            });
            settle(fixture);
            double afterTwo = read(() -> fixture.dialog.getHeight());
            assertTrue(afterTwo > initial, "Dialog grows with streamed content: " + initial + " -> " + afterTwo);

            onFx(() -> {
                StringBuilder rest = new StringBuilder();
                for (int i = 2; i < count; i++) rest.append(", Input(\"i").append(i).append("\")");
                fixture.view.push(rest + "])\n");
                fixture.view.flush();
            });
            settle(fixture);
            onFx(() -> {
                ScrollPane preview = (ScrollPane) fixture.root().lookup(".openui-dialog-scroll");
                preview.setVvalue(0.6);
                fixture.view.finish();
                fixture.view.flush();
                fixture.dialog = newStage(fixture.before);
                assertSame(preview, fixture.root().lookup(".openui-dialog-scroll"));
                assertEquals(0.6, preview.getVvalue(), 0.01);
            });
            settle(fixture);

            ScrollPane scroller = read(() -> (ScrollPane) fixture.root().lookup(".openui-dialog-scroll"));
            onFx(() -> {
                Stage dialog = fixture.dialog;
                assertTrue(dialog.getHeight() > afterTwo);
                assertTrue(dialog.getHeight() <= limit + 1, "Capped by the screen: " + dialog.getHeight());
                assertTrue(dialog.getHeight() >= limit - 1, "Uses the screen before scrolling: " + dialog.getHeight());
                assertTrue(dialog.getY() + dialog.getHeight() <= screen.getMaxY() + 0.5);
                assertNotNull(scroller);
                assertTrue(scroller.getContent().getLayoutBounds().getHeight()
                        > scroller.getViewportBounds().getHeight() + 100, "Body scrolls");
                Button close = all(fixture.root(), Button.class).stream()
                        .filter(b -> "Close dialog".equals(b.getAccessibleText())).findFirst().orElseThrow();
                for (Node pinned : List.of(close, fixture.root().lookup(".openui-modal-title"))) {
                    Bounds bounds = pinned.localToScene(pinned.getBoundsInLocal());
                    assertTrue(bounds.getMinY() >= 0 && bounds.getMaxY() <= dialog.getScene().getHeight(),
                            "Title and close control stay on screen: " + bounds);
                }
                assertEquals("typed by the user", first.getText());
                assertSame(first, all(fixture.root(), TextField.class).get(0));
                first.requestFocus();
            });

            for (int i = 0; i < count; i++) {
                int step = i;
                onFx(() -> {
                    Node owner = fixture.dialog.getScene().getFocusOwner();
                    owner.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.TAB,
                            false, false, false, false));
                    layout(fixture.dialog);
                    Node focused = fixture.dialog.getScene().getFocusOwner();
                    assertInstanceOf(TextField.class, focused, "Tab " + step + " reaches the next field");
                    assertNotSame(owner, focused);
                    Bounds field = focused.localToScene(focused.getBoundsInLocal());
                    Bounds window = scroller.localToScene(scroller.getBoundsInLocal());
                    assertTrue(field.getMinY() >= window.getMinY() - 1 && field.getMaxY() <= window.getMaxY() + 1,
                            "Field " + step + " is scrolled into view: " + field + " in " + window);
                });
            }
            onFx(() -> assertTrue(scroller.getVvalue() > 0.9, "vvalue=" + scroller.getVvalue()));
        } finally {
            close(fixture);
        }
    }

    @Test
    @Tag("windowGeometry")
    void galleryPreviewWithLongDetailsStaysOnScreenAndScrolls() {
        assumeReliableWindowGeometry();
        var fixture = open();
        try {
            onFx(() -> {
                String details = "A long description of this photo. ".repeat(600);
                fixture.view.setText("root = ImageGallery([{src: \"\", alt: \"Photo\", details: \""
                        + details + "\"}])");
                fixture.view.flush();
                fixture.view.getScene().getRoot().applyCss();
                fixture.view.getScene().getRoot().layout();
                Node tile = ((Parent) fixture.view.lookup(".openui-image-gallery")).getChildrenUnmodifiable().get(0);
                tile.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER,
                        false, false, false, false));
                fixture.dialog = newStage(fixture.before);
            });
            settle(fixture);
            onFx(() -> {
                assertTrue(fixture.dialog.getHeight() <= Screen.getPrimary().getVisualBounds().getHeight(),
                        "height=" + fixture.dialog.getHeight());
                ScrollPane scroller = (ScrollPane) fixture.root().lookup(".openui-dialog-scroll");
                assertTrue(scroller.getContent().getLayoutBounds().getHeight()
                        > scroller.getViewportBounds().getHeight() + 100);
            });
        } finally {
            close(fixture);
        }
    }

    @Test
    void aUrlCutOffByTheEndOfTheStreamIsNeverRequested() {
        withLoader(attempted -> {
            for (String program : new String[]{
                    "root = Stack([Image(\"alt\",\"https://exam",
                    "root = Stack([Image(\"alt\",'https://exam",
                    "root = Stack([Image(\"alt\",\"https:\\/\\/exam",
                    "root = Stack([Image(\"alt\", \"https://example.com/\" + \"pa",
                    "root = Stack([a])\na = Image(\"alt\", $u)\n$u = \"https://exam",
                    "root = Stack([a])\na = ImageBlock(\"https://exam",
                    "```openui\nroot = Stack([Image(\"alt\",\"https://exam\n",
            }) {
                OpenUIView view = stream(program);
                assertTrue(view.isIncomplete(), program);
                assertEquals(List.of(), attempted, program);
                assertNotNull(view.lookup(".openui-image-placeholder"), program);
            }
        });
    }

    @Test
    void completeUrlsStillLoadWhenSomethingElseWasCutOff() {
        withLoader(attempted -> {
            stream("root = Stack([Image(\"a\",\"https://example.com/a.png\"), Image(\"b\",\"https://exam");
            assertEquals(List.of("https://example.com/a.png"), attempted);

            attempted.clear();
            ComponentSupport.clearImageCache();
            stream("root = Stack([Image(\"a\",\"https://example.com/png\"), TextContent(\"png");
            assertEquals(List.of("https://example.com/png"), attempted);

            // The quote closed, so the URL is whole even though the call never did.
            attempted.clear();
            ComponentSupport.clearImageCache();
            stream("root = Stack([Image(\"a\",\"https://example.com/b.png\"");
            assertEquals(List.of("https://example.com/b.png"), attempted);

            // The same frame loads once the whole program arrives.
            attempted.clear();
            ComponentSupport.clearImageCache();
            OpenUIView view = stream("root = Image(\"a\",\"https://exam");
            Node frame = view.lookup(".openui-image-frame");
            view.setText("root = Image(\"a\",\"https://exam\")");
            view.flush();
            assertSame(frame, view.lookup(".openui-image-frame"));
            assertEquals(List.of("https://exam"), attempted);
        });
    }

    private static OpenUIView stream(String program) {
        OpenUIView view = new OpenUIView(StandardLibrary.load(), registry);
        view.push(program);
        view.flush();
        view.finish();
        view.flush();
        return view;
    }

    private static void withLoader(java.util.function.Consumer<List<String>> test) {
        FxTestSupport.runOnFxAndWait(() -> {
            List<String> attempted = new ArrayList<>();
            ComponentSupport.clearImageCache();
            ComponentSupport.setImageLoader(url -> {
                attempted.add(url);
                return new WritableImage(8, 8);
            });
            try {
                test.accept(attempted);
            } finally {
                ComponentSupport.setImageLoader(null);
                ComponentSupport.clearImageCache();
            }
        });
    }

    private static final class Fixture {
        OpenUIView view;
        Stage host;
        Stage dialog;
        Set<Window> before;

        Parent root() {
            return dialog.getScene().getRoot();
        }
    }

    private static Fixture open() {
        return read(() -> {
            Fixture fixture = new Fixture();
            fixture.view = new OpenUIView(StandardLibrary.load(), registry);
            fixture.host = new Stage();
            fixture.host.setScene(new Scene(fixture.view, 800, 600));
            fixture.host.show();
            fixture.before = Set.copyOf(Window.getWindows());
            return fixture;
        });
    }

    private static void close(Fixture fixture) {
        onFx(() -> {
            fixture.view.reset();
            fixture.view.flush();
            for (Window window : List.copyOf(Window.getWindows())) {
                if (window instanceof Stage stage && !fixture.before.contains(window)) stage.close();
            }
            fixture.host.close();
        });
    }

    private static void onFx(Runnable task) {
        FxTestSupport.runOnFxAndWait(task);
    }

    private static <T> T read(Supplier<T> supplier) {
        AtomicReference<T> value = new AtomicReference<>();
        onFx(() -> value.set(supplier.get()));
        return value.get();
    }

    /** A resized window reaches its scene on a later pulse, so wait until the two agree. */
    private static void settle(Fixture fixture) {
        int stable = 0;
        for (int attempt = 0; attempt < 200 && stable < 3; attempt++) {
            boolean agreed = read(() -> {
                Scene scene = fixture.dialog.getScene();
                boolean matches = Math.abs(scene.getHeight() + scene.getY() - fixture.dialog.getHeight()) <= 2;
                layout(fixture.dialog);
                return matches;
            });
            stable = agreed ? stable + 1 : 0;
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        }
        assertEquals(3, stable, "Dialog never settled");
    }

    private static Stage newStage(Set<Window> before) {
        return Window.getWindows().stream()
                .filter(w -> w instanceof Stage && !before.contains(w) && w.isShowing())
                .map(Stage.class::cast).findFirst().orElseThrow();
    }

    private static void layout(Stage stage) {
        // Twice: a virtualized stack measures offscreen rows in the first pass.
        for (int i = 0; i < 2; i++) {
            stage.getScene().getRoot().applyCss();
            stage.getScene().getRoot().layout();
            stage.getScene().snapshot(null);
        }
    }

    private static <T extends Node> List<T> all(Node root, Class<T> type) {
        List<T> out = new ArrayList<>();
        if (type.isInstance(root)) out.add(type.cast(root));
        if (root instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) out.addAll(all(child, type));
        }
        return out;
    }

    /**
     * These checks measure real window geometry. Monocle and macOS report it exactly. Xvfb has no
     * window manager to apply resizes and Windows reports decorated sizes, so CI runs them under
     * Monocle (see the "Window geometry" step in ci.yml) instead of the native toolkit there.
     */
    private static void assumeReliableWindowGeometry() {
        boolean monocle = "Monocle".equals(System.getProperty("glass.platform"));
        boolean mac = System.getProperty("os.name", "").toLowerCase().contains("mac");
        boolean managed = Boolean.parseBoolean(System.getenv("OPENUI_FX_WINDOW_MANAGER"));
        assumeTrue(monocle || mac || managed, "Window geometry needs Monocle, macOS or a window manager");
    }
}
