package dev.openuifx.adapter;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import dev.openuifx.components.support.ComponentSupport;
import javafx.scene.control.Button;
import javafx.scene.image.WritableImage;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

class ProgramTailTest {
    private static OpenUIView finished(String source) {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        view.push(source);
        view.flush();
        view.finish();
        view.flush();
        return view;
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

    private static void assertSkipped(String source) {
        var view = finished(source);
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
                cap = TextContent("https://example.com/photo.png""", "https://example.com/photo.png");
    }

    @Test void escapedBackslashBeforeClosingQuoteIsComplete() throws Exception {
        assertLoaded("root = Image(\"alt\", \"https://example.com/a\\\\\"", "https://example.com/a\\");
    }

    private void assertLoaded(String source, String expected) throws Exception {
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
                assertTrue(loads.isEmpty());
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
