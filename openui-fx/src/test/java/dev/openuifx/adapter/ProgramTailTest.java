package dev.openuifx.adapter;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import dev.openuifx.components.support.ComponentSupport;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.TextField;
import javafx.scene.image.WritableImage;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

class ProgramTailTest {
    @Test void editableUrlChecksOriginalValueBeforeOpening() throws Exception {
        fx(() -> {
            var view = finished("root = Stack([EditableTable(\"links\", [{type: \"url\", key: \"u\", header: \"URL\"}], [{id: \"r1\", values: [\"https://example.com/partial");
            var urls = new ArrayList<String>();
            view.setUrlOpener(urls::add);
            var button = (Button) view.lookup(".openui-url-open-btn");
            button.fire();
            assertEquals(List.of(), urls);
            assertTrue(button.isDisabled());
            ((TextField) view.lookup(".openui-input-url")).setText("https://example.com/full");
            button.fire();
            assertEquals(List.of("https://example.com/full"), urls);
        });
    }

    @Test void streamedUrlsRespectTruncationAndPolicyAcrossComponents() throws Exception {
        fx(() -> {
            for (var entry : Map.of(
                    ".button", "Button(\"Go\", @OpenUrl(url))",
                    ".openui-list-item-clickable", "ListBlock([ListItem(\"Go\", \"Info\", null, \"Open\", @OpenUrl(url))])",
                    ".openui-card-tile-clickable", "ContextCardBlock([ContextCardItem(\"id\", \"Go\", \"Info\")], \"grid\", false, @OpenUrl(url))",
                    ".openui-md-link", "MarkDownRenderer(\"[Go](\" + url + \")\")").entrySet()) {
                String source = "root = " + entry.getValue() + "\nurl = \"https://example.com/partial";
                for (boolean complete : List.of(false, true)) {
                    var view = finished(source + (complete ? "\"" : ""));
                    var urls = new ArrayList<String>();
                    view.setUrlOpener(urls::add);
                    var node = view.lookup(entry.getKey());
                    assertNotNull(node, source);
                    Runnable click = node instanceof ButtonBase button
                            ? button::fire : () -> node.getOnMouseClicked().handle(null);
                    view.setUrlPolicy(url -> false);
                    click.run();
                    assertTrue(urls.isEmpty(), source);
                    view.setUrlPolicy(url -> true);
                    click.run();
                    assertEquals(complete ? List.of("https://example.com/partial") : List.of(), urls, source);
                }
            }
        });
    }

    private static OpenUIView finished(String source) {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        new Scene(view);
        view.push(source);
        view.flush();
        view.finish();
        view.flush();
        return view;
    }

    @Test void unfinishedButtonLabelCannotSendFallbackMessage() throws Exception {
        fx(() -> assertSkipped("root = Button(\"Partial"));
    }

    @Test void trailingEscapesBlockTheWholeAction() throws Exception {
        fx(() -> {
            for (int count = 1; count <= 3; count++) {
                String escapes = "\\".repeat(count);
                assertSkipped("root = Button(\"Go\",@ToAssistant(\"Hello" + escapes);
                assertSkipped("root = Button(\"Go\",Action([@ToAssistant(\"hello\"),@ToAssistant(\"Bye" + escapes);
            }
        });
    }

    @Test void incompleteActionNamesNeverFallBackOrRunEarlierSteps() throws Exception {
        fx(() -> {
            assertSkipped("root = Button(\"Go\",@OpenUr");
            assertSkipped("root = Button(\"Go\",Action([@ToAssistant(\"Hello\"),@OpenUr");
            assertSkipped("root = Button(\"Go\",@");
            assertSkipped("root = Button(\"Go\",@OpenUr(");
            assertSkipped("root = Button(\"Go\",@OpenUr())");
            assertSkipped("root = Button(\"Go\",Action([@ToAssistant(\"Hello\"),@OpenUr()]))");
            var view = finished("root = Stack([Button(\"Go\"),Button(\"Other\",@OpenUr");
            var messages = new ArrayList<String>();
            view.setActionListener(event -> messages.add(event.humanFriendlyMessage()));
            view.lookupAll(".button").forEach(node -> ((Button) node).fire());
            assertEquals(List.of("Go"), messages);
        });
    }

    @Test void incompleteExpressionsSkipEveryStep() throws Exception {
        fx(() -> {
            String prefix = "root = Button(\"Go\", Action([@ToAssistant(\"First\"), ";
            for (String tail : List.of("@OpenUrl(\"https://example.com\" +",
                    "@OpenUrl(\"https://example.com\"", "@OpenUrl(\"https://example.com\" +)]))",
                    "@ToAssistant(\"Next\", {ids: [1, 2", "@ToAssistant(\"Next\", {id: 1",
                    "@ToAssistant(\"Next\"),", "@ToAssistant(\"Next\")]", "@OpenUr(\"https://example.com\")]))"))
                assertSkipped(prefix + tail);
            assertSkipped("root = Button(\"Go\", @OpenUrl(\"https://example.com\" +");
            assertSkipped("root = Button(\"Go\", send)\nsend = Action([@ToAssistant(\"First\"),");
        });
    }

    @Test void explicitInvalidActionsNeverSendTheLabel() throws Exception {
        fx(() -> {
            assertSkipped("root = Button(\"Go\", @OpenUr(\"https://example.com");
            assertSkipped("root = Button(\"Go\", @OpenUr(\"https://example.com\"))");
        });
    }

    // An explicit null skips the optional action (§1.5), so the button keeps its default action
    // (§6.3). react-ui's Button sends its label when props.action is null.
    @Test void explicitNullActionSendsTheLabel() throws Exception {
        fx(() -> {
            for (String source : List.of("root = Button(\"Save\", null, \"secondary\")", "root = Button(\"Save\", null)")) {
                var view = finished(source);
                var sent = new ArrayList<String>();
                view.setAssistantListener((message, context, form) -> sent.add(message));
                ((Button) view.lookup(".button")).fire();
                view.flush();
                assertEquals(List.of("Save"), sent, source);
                assertTrue(view.getErrors().isEmpty(), view.getErrors()::toString);
            }
        });
    }

    @Test void completeActionDoesNotRequireClosingTheButton() throws Exception {
        fx(() -> {
            var view = finished("root = Button(\"Go\", @ToAssistant(\"Done\")");
            var sent = new ArrayList<String>();
            view.setActionListener(event -> sent.add(event.humanFriendlyMessage()));
            ((Button) view.lookup(".button")).fire();
            assertEquals(List.of("Done"), sent);
        });
    }

    @Test void monidQuickStartMountsBothViews() throws Exception {
        String doc = Files.readString(Path.of("../docs/monid.md"));
        String source = doc.split("```openui", 2)[1].split("```", 2)[0];
        fx(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            new Scene(view);
            view.setToolProvider((name, args) -> new CompletableFuture<>());
            view.push(source);
            view.flush();
            view.finish();
            view.flush();
            assertTrue(view.getErrors().isEmpty(), view.getErrors()::toString);
            assertNotNull(view.lookup(".openui-chart-container"));
            assertNotNull(view.lookup(".openui-table-wrapper"));
        });
    }

    private static void assertSkipped(String source) {
        var view = finished(source);
        view.setUrlOpener(url -> fail(source + " opened " + url));
        view.setActionListener(event -> fail(source + " dispatched " + event));
        ((Button) view.lookup(".button")).fire();
        view.flush();
        assertTrue(view.getErrors().stream().anyMatch(e -> e.getMessage().contains("Action skipped")), source);
    }

    @Test void unterminatedActionArgumentsBlockDispatch() throws Exception {
        fx(() -> {
            for (String action : List.of("@OpenUrl(\"https://evil.com", "@ToAssistant(\"Hi\", {topic: \"par",
                    "Action([@ToAssistant(\"First\"), @OpenUrl(\"https://evil.com",
                    "@Set($name, \"par")) {
                var view = finished("root = Button(\"Visit\", " + action);
                var opened = new ArrayList<String>();
                view.setUrlOpener(opened::add);
                var before = view.getState();
                view.setActionListener(event -> fail(event.toString()));
                ((Button) view.lookup(".button")).fire();
                view.flush();
                assertTrue(opened.isEmpty());
                assertEquals(before, view.getState(), action);
                assertTrue(view.getErrors().stream().anyMatch(e -> e.getMessage().contains("unterminated")), action);
            }
        });
    }

    @Test void completeActionSurvivesEqualUnfinishedText() throws Exception {
        fx(() -> {
            var view = finished("root = Button(\"Visit\", @OpenUrl(\"https://example.com\"))\ncap = TextContent(\"https://example.com");
            var opened = new ArrayList<String>();
            view.setUrlOpener(opened::add);
            ((Button) view.lookup(".button")).fire();
            assertEquals(List.of("https://example.com"), opened);
        });
    }

    @Test void completeImageSurvivesEqualUnfinishedCaption() throws Exception {
        assertLoaded("""
                root = Stack([img, cap])
                img = Image("alt", "https://example.com/photo.png")
                cap = TextContent("https://example.com/photo.png""", "https://example.com/photo.png", true);
    }

    @Test void escapedBackslashBeforeClosingQuoteIsComplete() throws Exception {
        assertLoaded("root = Image(\"alt\", \"https://example.com/a\\\\\"", "https://example.com/a\\", false);
    }

    /** Loads {@code expected} once: before the end signal when {@code early}, since its statement has ended. */
    private void assertLoaded(String source, String expected, boolean early) throws Exception {
        fx(() -> {
            var loads = new ArrayList<String>();
            ComponentSupport.clearImageCache();
            ComponentSupport.setImageLoader(url -> {
                loads.add(url);
                return new WritableImage(1, 1);
            });
            try {
                var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
                // A literal backslash is outside the default URI policy.
                view.setUrlPolicy(expected::equals);
                view.push(source);
                view.flush();
                assertEquals(early ? List.of(expected) : List.of(), loads);
                view.finish();
                view.flush();
                assertEquals(List.of(expected), loads);
            } finally {
                ComponentSupport.setImageLoader(null);
                ComponentSupport.clearImageCache();
            }
        });
    }

    @Test void explicitRootInPatchTakesPrecedenceOverFallback() throws Exception {
        fx(() -> {
            var view = finished("page = Stack([t])\nt = TextContent(\"Keep\")");
            view.applyPatch("page = Stack([])\nroot = Stack([t])");
            view.flush();
            assertEquals("t = TextContent(\"Keep\")\nroot = Stack([t])", view.getText());
        });
    }

    @Test void patchPrunesFromFallbackEntryImmediatelyAndAtFinish() throws Exception {
        fx(() -> {
            String source = "t = TextContent(\"Keep\")\npage = Stack([t, u])\nu = TextContent(\"Drop\")";
            for (boolean streaming : List.of(false, true)) {
                var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
                if (streaming) view.push(source);
                else view.setText(source);
                view.flush();
                view.applyPatch("page = Stack([t])");
                if (streaming) view.finish();
                view.flush();
                assertEquals("t = TextContent(\"Keep\")\npage = Stack([t])", view.getText());
            }
        });
    }
}
