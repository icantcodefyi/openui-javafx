package dev.openuifx.components;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.Theme;
import dev.openuifx.api.Themes;
import dev.openuifx.components.support.ComponentSupport;
import dev.openuifx.components.support.ViewportVBox;
import dev.openuifx.components.testdouble.FxTestSupport;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;
import javafx.stage.Window;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression tests for:
 * 1. Modal & ImageGallery preview stylesheets, deferred initial $open=true, dark-mode sync, and unmount cleanup.
 * 2. Image URL policy enforcement and streaming load suppression / cache hygiene.
 * 3. ViewportVBox keyboard Tab/Shift+Tab traversal, deep ScrollPane discovery, and resize height caching.
 */
class ModalImageAndViewportTraversalTest {

    // Valid 1x1 transparent PNG
    private static final String PNG_1X1_DATA_URI =
            "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==";

    private static ComponentRegistry registry;

    @BeforeAll
    static void setup() {
        FxTestSupport.ensureToolkit();
        registry = StandardComponents.createRegistry();
    }

    // ── 1. Modal & ImageGallery preview ──────────────────────────────────────

    @Test
    void streamedLiteralModalIsNonBlockingAndStaysDismissed() {
        FxTestSupport.runOnFxAndWait(() -> {
            OpenUIView view = new OpenUIView(StandardLibrary.load(), registry);
            Stage host = new Stage();
            host.setScene(new Scene(view, 640, 480));
            host.show();
            Set<Window> before = Set.copyOf(Window.getWindows());
            try {
                view.push("""
                        root = Stack([Modal("Alert", true, [tail])])
                        """);
                view.flush();
                Stage dialog = findNewStage(before, host);
                assertNotNull(dialog);
                assertTrue(view.isStreaming());
                assertEquals(Modality.NONE, dialog.getModality());
                dialog.fireEvent(new WindowEvent(dialog, WindowEvent.WINDOW_CLOSE_REQUEST));
                assertFalse(dialog.isShowing());
                view.push("tail = TextContent(\"More\")\n");
                view.flush();
                assertNull(findNewStage(before, host));
                view.finish();
                view.flush();
                assertNull(findNewStage(before, host));
            } finally {
                view.reset();
                view.flush();
                closeExtraStages(before, host);
                host.close();
            }
        });
    }

    @Test
    void customThemeRecolorsMountedControlsAndModalAndCloseWritesBinding() {
        FxTestSupport.runOnFxAndWait(() -> {
            OpenUIView view = new OpenUIView(StandardLibrary.load(), registry);
            Stage host = new Stage();
            host.setScene(new Scene(view, 640, 480));
            host.show();
            Set<Window> before = Set.copyOf(Window.getWindows());
            try {
                view.setText("""
                        $open = true
                        root = Stack([Card([Button("Save")]), Modal("Alert", $open, [Card([Button("OK")])])])
                        """);
                view.flush();
                Stage dialog = findNewStage(before, host);
                assertNotNull(dialog);
                assertEquals(Modality.WINDOW_MODAL, dialog.getModality());
                Region card = (Region) view.lookup(".openui-card-card");
                Region button = (Region) view.lookup(".openui-btn-primary");
                view.setStyle("-fx-opacity: 0.95;");
                view.setTheme(new Theme() {
                    public String accent() { return "#175599"; }
                    public String foreground() { return "#111111"; }
                    public String muted() { return "#555555"; }
                    public String surface() { return "#ffeeaa"; }
                    public String border() { return "#999999"; }
                    public List<String> palette() { return List.of(accent()); }
                    public boolean dark() { return false; }
                });
                view.flush();
                view.applyCss();
                Parent wrapper = dialog.getScene().getRoot();
                wrapper.applyCss();
                assertEquals(Color.web("#175599"), button.getBackground().getFills().get(0).getFill());
                assertEquals(Color.web("#ffeeaa"), card.getBackground().getFills().get(0).getFill());
                Region modalCard = (Region) wrapper.lookup(".openui-card-card");
                assertEquals(Color.web("#ffeeaa"), modalCard.getBackground().getFills().get(0).getFill());
                view.setDark(false);
                view.flush();
                view.applyCss();
                assertEquals("-fx-opacity: 0.95;", view.getStyle());
                assertEquals(Color.web(Themes.LIGHT.surface()), card.getBackground().getFills().get(0).getFill());
                dialog.fireEvent(new WindowEvent(dialog, WindowEvent.WINDOW_CLOSE_REQUEST));
                view.flush();
                assertEquals(false, view.getState().get("$open"));
                assertFalse(dialog.isShowing());
            } finally {
                view.reset();
                view.flush();
                closeExtraStages(before, host);
                host.close();
            }
        });
    }

    @Test
    void wrappingCardsRecoverHeightAfterWidthRoundTrip() {
        FxTestSupport.runOnFxAndWait(() -> {
            OpenUIView view = new OpenUIView(StandardLibrary.load(), registry);
            ScrollPane pane = new ScrollPane(view);
            pane.setFitToWidth(true);
            pane.setManaged(false);
            new Scene(new StackPane(pane), 960, 400);
            String card = "Card([TextContent(\"" + "A paragraph of wrapping text. ".repeat(12) + "\")])";
            view.setText("root = Stack([" + String.join(",", java.util.Collections.nCopies(30, card)) + "])");
            view.flush();
            ViewportVBox stack = assertInstanceOf(ViewportVBox.class, view.getChildren().get(0));
            double wide = layoutCards(pane, stack, 960);
            double narrow = layoutCards(pane, stack, 360);
            assertTrue(narrow > wide * 1.25, wide + " -> " + narrow);
            assertEquals(wide, layoutCards(pane, stack, 960), 2);
        });
    }

    private static double layoutCards(ScrollPane pane, ViewportVBox stack, double width) {
        pane.resize(width, 400);
        for (double scroll : List.of(0.0, 0.5, 0.0)) {
            pane.setVvalue(scroll);
            pane.applyCss();
            pane.layout();
        }
        assertTrue(stack.getChildren().size() < 15);
        return stack.getHeight();
    }

    @Test
    void modalOpensOnInitialTrueCopiesViewStylesheetsSyncsDarkModeAndClosesOnReset() {
        FxTestSupport.runOnFxAndWait(() -> {
            OpenUIView view = new OpenUIView(StandardLibrary.load(), registry);
            // Embedded app: host Scene has NO OpenUI stylesheets (OpenUIView holds them on the node).
            Scene hostScene = new Scene(view, 800, 600);
            assertTrue(hostScene.getStylesheets().isEmpty(), "Embedded host scene starts with 0 stylesheets");
            Stage hostStage = new Stage();
            hostStage.setScene(hostScene);
            hostStage.show();

            Set<Window> beforeWindows = Set.copyOf(Window.getWindows());
            try {
                // 1b. Initial $open = true must open a real dialog Stage once attached to the scene/window
                view.setText("""
                        $open = true
                        root = Stack([Modal("Confirm Action", $open, [TextContent("Are you sure?")], "md")])
                        """);
                view.flush();

                Stage dialog = findNewStage(beforeWindows, hostStage);
                assertNotNull(dialog, "Initial $open=true should open a dialog Stage once mounted");
                assertTrue(dialog.isShowing());
                assertSame(hostStage, dialog.getOwner());
                assertEquals("Confirm Action", dialog.getTitle());

                // Anchor must NOT be left in inline fallback mode
                StackPane anchor = (StackPane) view.lookup(".openui-modal-anchor");
                assertNotNull(anchor);
                assertFalse(anchor.isVisible(), "Anchor must not stay visible inline when Stage opened");
                assertTrue(anchor.getChildren().isEmpty(), "Anchor must not retain inline sheet when Stage opened");

                // 1a. Dialog scene must inherit OpenUIView's node-level stylesheets
                List<String> dialogSheets = dialog.getScene().getStylesheets();
                assertFalse(dialogSheets.isEmpty(), "Dialog scene must copy node-level stylesheets from OpenUIView");
                assertTrue(dialogSheets.stream().anyMatch(s -> s.contains("openui-fx.css")),
                        "Expected openui-fx.css in " + dialogSheets);
                assertTrue(dialogSheets.stream().anyMatch(s -> s.contains("openui-fx-components.css")),
                        "Expected openui-fx-components.css in " + dialogSheets);

                // 1c. Dark mode toggles after creation must sync to the open dialog
                Node wrapper = dialog.getScene().getRoot();
                assertFalse(wrapper.getStyleClass().contains("openui-dark"));
                assertFalse(wrapper.getStyleClass().contains("dark"));

                view.setDark(true);
                view.flush();
                assertTrue(wrapper.getStyleClass().contains("openui-dark"), "Dark class must sync to open dialog");
                assertTrue(wrapper.getStyleClass().contains("dark"), "Base dark class must sync to open dialog");

                view.setDark(false);
                view.flush();
                assertFalse(wrapper.getStyleClass().contains("openui-dark"), "Light toggle must clear openui-dark");
                assertFalse(wrapper.getStyleClass().contains("dark"), "Light toggle must clear dark");

                // 1d. reset() / unmount must close the dialog Stage (no leak)
                view.reset();
                view.flush();
                assertFalse(dialog.isShowing(), "Dialog Stage must close when OpenUIView resets");
                assertFalse(Window.getWindows().contains(dialog), "Dialog Stage must not remain in Window.getWindows()");
            } finally {
                view.reset();
                view.flush();
                closeExtraStages(beforeWindows, hostStage);
                hostStage.close();
            }
        });
    }

    @Test
    void modalDefersOpeningUntilSceneGetsWindowAndClosesOnUnmount() {
        FxTestSupport.runOnFxAndWait(() -> {
            OpenUIView view = new OpenUIView(StandardLibrary.load(), registry);
            Set<Window> beforeWindows = Set.copyOf(Window.getWindows());
            Stage hostStage = new Stage();
            try {
                // Render with $open = true BEFORE view has a Scene or Window
                view.setText("""
                        $open = true
                        root = Stack([Modal("Deferred Modal", $open, [TextContent("Body")], "sm")])
                        """);
                view.flush();

                // Headless before scene: inline fallback is active, no Stage yet
                assertNull(findNewStage(beforeWindows, hostStage));
                StackPane anchor = (StackPane) view.lookup(".openui-modal-anchor");
                assertNotNull(anchor);
                assertTrue(anchor.isVisible());

                // Attach to a Scene without a Window yet: still headless inline fallback
                Scene scene = new Scene(view, 640, 480);
                assertNull(findNewStage(beforeWindows, hostStage));
                assertTrue(anchor.isVisible());

                // Attach Scene to a Window: deferred modal promotes to a real dialog Stage
                hostStage.setScene(scene);
                hostStage.show();

                Stage dialog = findNewStage(beforeWindows, hostStage);
                assertNotNull(dialog, "Modal should promote to dialog Stage once scene gains a window");
                assertTrue(dialog.isShowing());
                assertEquals("Deferred Modal", dialog.getTitle());
                assertFalse(anchor.isVisible());
                assertTrue(anchor.getChildren().isEmpty());

                // Unmounting modal by replacing program content closes dialog Stage
                view.setText("root = TextContent(\"Replaced\")");
                view.flush();
                assertFalse(dialog.isShowing(), "Dialog Stage must close when Modal node is unmounted");
            } finally {
                view.reset();
                view.flush();
                closeExtraStages(beforeWindows, hostStage);
                hostStage.close();
            }
        });
    }

    @Test
    void imageGalleryPreviewTracksThemeCopiesStylesheetsAndClosesOnReset() {
        FxTestSupport.runOnFxAndWait(() -> {
            OpenUIView view = new OpenUIView(StandardLibrary.load(), registry);
            Scene hostScene = new Scene(view, 800, 600);
            assertTrue(hostScene.getStylesheets().isEmpty());
            Stage hostStage = new Stage();
            hostStage.setScene(hostScene);
            hostStage.show();

            Set<Window> beforeWindows = Set.copyOf(Window.getWindows());
            ComponentSupport.setImageLoader(url -> new WritableImage(10, 10));
            try {
                view.setTheme(new Theme() {
                    public String accent() { return "#FF00AA"; }
                    public String foreground() { return Themes.DARK.foreground(); }
                    public String muted() { return Themes.DARK.muted(); }
                    public String surface() { return Themes.DARK.surface(); }
                    public String border() { return Themes.DARK.border(); }
                    public List<String> palette() { return List.of(accent()); }
                    public boolean dark() { return true; }
                });
                view.setText("""
                        root = ImageGallery([{src: "https://example.com/a.png", alt: "Sample"}])
                        """);
                view.flush();
                hostScene.getRoot().applyCss();
                hostScene.getRoot().layout();

                Node gallery = view.lookup(".openui-image-gallery");
                assertNotNull(gallery);
                Node tile = ((Parent) gallery).getChildrenUnmodifiable().get(0);
                tile.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));

                Stage preview = findNewStage(beforeWindows, hostStage);
                assertNotNull(preview, "Firing gallery tile should open preview Stage");
                assertTrue(preview.isShowing());
                List<String> previewSheets = preview.getScene().getStylesheets();
                assertTrue(previewSheets.stream().anyMatch(s -> s.contains("openui-fx.css")),
                        "Gallery preview must copy openui-fx.css from OpenUIView");
                assertTrue(previewSheets.stream().anyMatch(s -> s.contains("openui-fx-components.css")),
                        "Gallery preview must copy openui-fx-components.css from OpenUIView");

                Parent wrapper = preview.getScene().getRoot();
                assertTrue(wrapper.getStyle().contains("-oui-accent: #FF00AA"));
                assertTrue(wrapper.getStyleClass().contains("openui-dark"));
                view.setDark(false);
                view.flush();
                assertTrue(preview.isShowing());
                assertTrue(wrapper.getStyle().isEmpty());
                assertFalse(wrapper.getStyleClass().contains("openui-dark"));
                assertFalse(wrapper.getStyleClass().contains("dark"));

                // Unmounting gallery closes preview Stage cleanly
                view.reset();
                view.flush();
                assertFalse(preview.isShowing(), "Gallery preview Stage should close when owner leaves scene");
            } finally {
                ComponentSupport.setImageLoader(null);
                ComponentSupport.clearImageCache();
                view.reset();
                view.flush();
                closeExtraStages(beforeWindows, hostStage);
                hostStage.close();
            }
        });
    }

    // ── 2. Image security & streaming ────────────────────────────────────────

    @Test
    void imageLoaderEnforcesUrlPolicyRejectsFileAndJarAllowsHttpAndDataImages() {
        FxTestSupport.runOnFxAndWait(() -> {
            List<String> attempted = new ArrayList<>();
            ComponentSupport.clearImageCache();
            ComponentSupport.setImageLoader(url -> {
                attempted.add(url);
                return new WritableImage(10, 10);
            });
            try {
                OpenUIView view = new OpenUIView(StandardLibrary.load(), registry);

                // Default policy rejects file:, jar:, javascript:, and data:text/html
                view.setText("""
                        root = Stack([
                            Image("local", "file:///etc/passwd"),
                            Image("jar", "jar:file:///app.jar!/secret.png"),
                            Image("js", "javascript:alert(1)"),
                            Image("html", "data:text/html,<h1>nope</h1>")
                        ])
                        """);
                view.flush();
                assertTrue(attempted.isEmpty(), "Disallowed schemes must never invoke image loader, got: " + attempted);

                // Default policy allows http(s) and data:image/*
                view.setText("""
                        root = Stack([
                            Image("https", "https://cdn.example.com/a.png"),
                            Image("http", "http://cdn.example.com/b.png"),
                            Image("data", "%s")
                        ])
                        """.formatted(PNG_1X1_DATA_URI));
                view.flush();
                assertEquals(List.of(
                        "https://cdn.example.com/a.png",
                        "http://cdn.example.com/b.png",
                        PNG_1X1_DATA_URI
                ), attempted);

                // Custom OpenUIView.setUrlPolicy restricts network URLs and can opt in to specific prefixes
                attempted.clear();
                OpenUIView restricted = new OpenUIView(StandardLibrary.load(), registry);
                restricted.setUrlPolicy(u -> u.startsWith("https://trusted.example/"));
                // Note: https://cdn.example.com/a.png is already in IMAGE_CACHE from above; policy must STILL block it!
                restricted.setText("""
                        root = Stack([
                            Image("cached-but-blocked", "https://cdn.example.com/a.png"),
                            Image("blocked", "https://evil.example/x.png"),
                            Image("allowed", "https://trusted.example/ok.png")
                        ])
                        """);
                restricted.flush();
                assertEquals(List.of("https://trusted.example/ok.png"), attempted);
                // A blocked image frame shows its alt text, as a browser does, not the cached image
                List<String> labels = findAll(restricted, Label.class).stream().map(Label::getText).toList();
                assertTrue(labels.containsAll(List.of("cached-but-blocked", "blocked")),
                        "Blocked images (including previously cached URLs) must show their alt text: " + labels);

                // Custom policy explicitly allowing a file: prefix is respected
                attempted.clear();
                OpenUIView fileAllowed = new OpenUIView(StandardLibrary.load(), registry);
                fileAllowed.setUrlPolicy(u -> u.startsWith("file:/trusted/"));
                fileAllowed.setText("""
                        root = Stack([
                            Image("ok", "file:/trusted/logo.png"),
                            Image("blocked", "file:/etc/passwd")
                        ])
                        """);
                fileAllowed.flush();
                assertEquals(List.of("file:/trusted/logo.png"), attempted);
            } finally {
                ComponentSupport.setImageLoader(null);
                ComponentSupport.clearImageCache();
            }

            // Default loader genuinely decodes data:image/png;base64,... without error
            Image decoded = ComponentSupport.loadImageAsync(PNG_1X1_DATA_URI);
            assertNotNull(decoded, "Default loader must decode valid data:image/png;base64");
            assertFalse(decoded.isError(), "Decoded data:image/png must not be in error state");
            assertEquals(1.0, decoded.getWidth());
            assertEquals(1.0, decoded.getHeight());
            assertNull(ComponentSupport.loadImageAsync("file:///etc/passwd"), "Default static loadImageAsync rejects file:");
            assertNull(ComponentSupport.loadImageAsync("jar:file:///x.jar!/a.png"), "Default static loadImageAsync rejects jar:");
            ComponentSupport.clearImageCache();
        });
    }

    @Test
    void streamingImageInTwoCharChunksLoadsOnceWithItsWholeUrlAndNeverCachesFailedUrls() {
        FxTestSupport.runOnFxAndWait(() -> {
            List<String> attempted = new ArrayList<>();
            ComponentSupport.clearImageCache();
            ComponentSupport.setImageLoader(url -> {
                attempted.add(url);
                return new WritableImage(16, 16);
            });
            try {
                OpenUIView view = new OpenUIView(StandardLibrary.load(), registry);
                String program = "root = Image(\"Mountain\", \"https://images.example.com/gallery/photo-42.png\")\n";

                // Stream in 2-character chunks. The URL loads once its call closes, before the end signal.
                int closed = program.indexOf(')') + 1;
                for (int i = 0; i < program.length(); i += 2) {
                    view.push(program.substring(i, Math.min(program.length(), i + 2)));
                    view.flush();
                    assertEquals(i + 2 < closed ? List.of() : List.of("https://images.example.com/gallery/photo-42.png"),
                            attempted, "Partial URLs must not start loads while streaming");
                }
                assertEquals(1, ComponentSupport.imageCacheSize(), "Only the whole URL is cached");

                // Finish streaming: the complete URL is not requested again
                view.finish();
                view.flush();
                assertEquals(List.of("https://images.example.com/gallery/photo-42.png"), attempted,
                        "Complete URL must load exactly once");
                assertEquals(1, ComponentSupport.imageCacheSize());

                // Failed loads must never pollute the cache
                ComponentSupport.clearImageCache();
                ComponentSupport.setImageLoader(url -> {
                    attempted.add(url);
                    return null;
                });
                OpenUIView view2 = new OpenUIView(StandardLibrary.load(), registry);
                view2.setText("root = Image(\"Missing\", \"https://images.example.com/missing.png\")");
                view2.flush();
                assertEquals(0, ComponentSupport.imageCacheSize(), "Failed image loads must not be cached");
            } finally {
                ComponentSupport.setImageLoader(null);
                ComponentSupport.clearImageCache();
            }
        });
    }

    // ── 3. ViewportVBox Tab traversal, deep ScrollPane, resize caching ───────

    @Test
    void tabAndShiftTabTraverseAllFortyFieldsInVirtualizedStack() {
        FxTestSupport.runOnFxAndWait(() -> {
            OpenUIView view = new OpenUIView(StandardLibrary.load(), registry);
            ScrollPane pane = new ScrollPane(view);
            pane.setFitToWidth(true);
            pane.setPrefViewportHeight(260);
            pane.setMaxHeight(260);

            Button beforeBtn = new Button("Before");
            Button afterBtn = new Button("After");
            VBox outer = new VBox(8, beforeBtn, pane, afterBtn);
            Scene scene = new Scene(outer, 640, 420);
            Stage stage = new Stage();
            stage.setScene(scene);
            stage.show();

            try {
                int fieldCount = 40;
                StringBuilder sb = new StringBuilder();
                sb.append("root = Stack([");
                for (int i = 0; i < fieldCount; i++) {
                    if (i > 0) sb.append(", ");
                    sb.append("f").append(i);
                }
                sb.append("], \"column\", \"s\")\n");
                for (int i = 0; i < fieldCount; i++) {
                    sb.append("f").append(i)
                            .append(" = FormControl(\"Field ").append(i)
                            .append("\", Input(\"field").append(i)
                            .append("\", \"Placeholder ").append(i).append("\"))\n");
                }

                view.setText(sb.toString());
                view.flush();
                outer.applyCss();
                outer.layout();
                scene.snapshot(null);
                // Trigger a viewport sync after pass 1 measures offscreen controls so they detach
                pane.setVvalue(0.01);
                pane.setVvalue(0.0);
                outer.applyCss();
                outer.layout();
                scene.snapshot(null);

                ViewportVBox stack = assertInstanceOf(ViewportVBox.class, view.getChildren().get(0));
                assertEquals(fieldCount, stack.getLogicalChildren().size());
                assertTrue(stack.getChildren().size() < 20,
                        "Expected offscreen fields to be culled, got " + stack.getChildren().size());

                // Collect the 40 TextFields from logicalChildren
                List<TextField> fields = new ArrayList<>(fieldCount);
                for (Node logicalChild : stack.getLogicalChildren()) {
                    TextField tf = findFirst(logicalChild, TextField.class);
                    assertNotNull(tf);
                    fields.add(tf);
                }

                // Focus field 0 and Tab forward through every single field 0 -> 39
                fields.get(0).requestFocus();
                assertSame(fields.get(0), scene.getFocusOwner());

                for (int i = 1; i < fieldCount; i++) {
                    fireTab(scene.getFocusOwner(), false);
                    assertSame(fields.get(i), scene.getFocusOwner(),
                            "Forward Tab should reach field " + i);
                }
                assertTrue(pane.getVvalue() > 0.8,
                        "Tabbing to field 39 should scroll ScrollPane near bottom, got vvalue=" + pane.getVvalue());

                // One more Tab exits the view to afterBtn
                fireTab(scene.getFocusOwner(), false);
                assertSame(afterBtn, scene.getFocusOwner(), "Tab past last field should exit view to After button");

                // Shift+Tab from afterBtn re-enters at field 39 and traverses all the way back to field 0
                fireTab(scene.getFocusOwner(), true);
                assertSame(fields.get(fieldCount - 1), scene.getFocusOwner(),
                        "Shift+Tab from After button should enter at field 39");

                for (int i = fieldCount - 2; i >= 0; i--) {
                    fireTab(scene.getFocusOwner(), true);
                    assertSame(fields.get(i), scene.getFocusOwner(),
                            "Shift+Tab should reach field " + i);
                }
                assertTrue(pane.getVvalue() < 0.2,
                        "Shift+Tab back to field 0 should scroll ScrollPane near top, got vvalue=" + pane.getVvalue());

                // Shift+Tab from field 0 exits the virtualized stack backwards
                fireTab(scene.getFocusOwner(), true);
                assertNotSame(fields.get(0), scene.getFocusOwner());
                assertFalse(fields.contains(scene.getFocusOwner()),
                        "Shift+Tab before field 0 should exit the Stack");
            } finally {
                view.reset();
                view.flush();
                stage.close();
            }
        });
    }

    @Test
    void viewportVBoxFindsDeepAncestorScrollPaneAndPreservesEstimatesOnResize() {
        FxTestSupport.runOnFxAndWait(() -> {
            ViewportVBox vvb = new ViewportVBox();
            vvb.setSpacing(10);
            List<Node> rows = new ArrayList<>();
            for (int i = 0; i < 40; i++) {
                double h = (i % 2 == 0) ? 180.0 : 240.0; // average 210px, far above default 80px estimate
                Region r = new Region();
                r.setPrefHeight(h);
                r.setMinHeight(h);
                r.setMaxHeight(h);
                rows.add(r);
            }
            vvb.setLogicalChildren(rows);

            // Nest ViewportVBox 12 levels deep inside a ScrollPane (> old limit of 8)
            Parent current = vvb;
            for (int depth = 0; depth < 12; depth++) {
                VBox wrapper = new VBox(current);
                wrapper.setFillWidth(true);
                current = wrapper;
            }
            ScrollPane pane = new ScrollPane(current);
            pane.setFitToWidth(true);

            Scene scene = new Scene(pane, 520, 300);
            Stage stage = new Stage();
            stage.setScene(scene);
            stage.show();

            try {
                pane.applyCss();
                pane.layout();
                // Trigger second pass so measured offscreen children detach
                pane.setVvalue(0.5);
                pane.applyCss();
                pane.layout();

                assertEquals(40, vvb.getLogicalChildren().size());
                assertTrue(vvb.getChildren().size() < 20,
                        "ViewportVBox nested 12 levels deep must find ScrollPane and virtualize, got " + vvb.getChildren().size());

                double expectedTotal = 20 * 180.0 + 20 * 240.0 + 39 * 10.0; // 8790.0
                double beforeResizePrefH = vvb.prefHeight(vvb.getWidth());
                assertEquals(expectedTotal, beforeResizePrefH, 2.0,
                        "Initial prefHeight should match measured sum");

                // Height-only resize: cached heights stay valid, prefHeight unchanged
                stage.setHeight(420);
                pane.applyCss();
                pane.layout();
                assertEquals(expectedTotal, vvb.prefHeight(vvb.getWidth()), 2.0,
                        "Height-only resize must not invalidate cachedHeights");

                // Width resize: must invalidate freshness for visible children while keeping estimates for offscreen ones
                stage.setWidth(460);
                pane.applyCss();
                pane.layout();
                double afterWidthResizePrefH = vvb.prefHeight(vvb.getWidth());
                assertEquals(expectedTotal, afterWidthResizePrefH, 2.0,
                        "Width resize must keep per-child height estimates instead of collapsing to 80px default");
                assertTrue(vvb.getChildren().size() < 20,
                        "Width resize must not re-attach all offscreen children at once");
            } finally {
                stage.close();
            }
        });
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private static void fireTab(Node target, boolean shiftDown) {
        assertNotNull(target, "Expected a focus owner to receive Tab");
        target.fireEvent(new KeyEvent(
                KeyEvent.KEY_PRESSED, "", "", KeyCode.TAB,
                shiftDown, false, false, false));
    }

    private static Stage findNewStage(Set<Window> before, Stage host) {
        for (Window w : Window.getWindows()) {
            if (w instanceof Stage s && s != host && !before.contains(s) && s.isShowing()) {
                return s;
            }
        }
        return null;
    }

    private static void closeExtraStages(Set<Window> before, Stage host) {
        List<Stage> extras = Window.getWindows().stream()
                .filter(w -> w instanceof Stage s && s != host && !before.contains(s))
                .map(Stage.class::cast)
                .collect(Collectors.toList());
        for (Stage s : extras) {
            s.close();
        }
    }

    private static <T extends Node> T findFirst(Node root, Class<T> cls) {
        if (cls.isInstance(root)) return cls.cast(root);
        if (root instanceof Parent p) {
            for (Node child : p.getChildrenUnmodifiable()) {
                T found = findFirst(child, cls);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static <T extends Node> List<T> findAll(Node root, Class<T> cls) {
        List<T> out = new ArrayList<>();
        collect(root, cls, out);
        return out;
    }

    private static <T extends Node> void collect(Node root, Class<T> cls, List<T> out) {
        if (cls.isInstance(root)) out.add(cls.cast(root));
        if (root instanceof Parent p) {
            for (Node child : p.getChildrenUnmodifiable()) collect(child, cls, out);
        }
    }
}
