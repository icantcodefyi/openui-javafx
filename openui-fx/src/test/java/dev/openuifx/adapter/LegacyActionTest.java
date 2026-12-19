package dev.openuifx.adapter;

import com.openui.lang.Library;
import com.openui.lang.OpenUIObject;
import com.openui.lang.OpenUIValue;
import dev.openuifx.LibrarySpec;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.ActionEvent;
import dev.openuifx.components.StandardComponents;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

/**
 * prompt.md §2.3: an action prop also takes the legacy action objects of {@code ActionExpression}.
 * They run as lang-core's v0.1 path runs them, never as the button's default message.
 */
class LegacyActionTest {
    private final List<ActionEvent> events = new ArrayList<>();
    private final List<String> urls = new ArrayList<>();
    private final List<String> messages = new ArrayList<>();

    private OpenUIView view(Library library, String program) {
        var view = new OpenUIView(library, StandardComponents.createRegistry());
        new Scene(view);
        view.addActionListener(events::add);
        view.addUrlOpener(urls::add);
        view.addAssistantListener((message, context, form) -> messages.add(message));
        view.setText(program);
        view.flush();
        return view;
    }

    private static void click(Parent root, String label) {
        var button = find(root, label);
        assertNotNull(button, "no button " + label);
        button.fire();
    }

    private static Button find(Node node, String label) {
        if (node instanceof Button b && label.equals(b.getText())) return b;
        if (node instanceof Parent p) for (Node child : p.getChildrenUnmodifiable()) {
            var found = find(child, label);
            if (found != null) return found;
        }
        return null;
    }

    @Test void openUrlObjectOpensTheUrl() throws Exception {
        fx(() -> {
            var view = view(StandardLibrary.load(), "root = Button(\"Docs\", {type: \"open_url\", url: \"https://example.com\"})");
            assertTrue(view.getErrors().isEmpty(), view.getErrors()::toString);
            click(view, "Docs");
            view.flush();
            assertEquals(List.of("https://example.com"), urls);
            assertTrue(messages.isEmpty(), messages::toString);
            assertEquals(1, events.size());
            assertEquals("open_url", events.get(0).type());
            assertEquals(Map.of("url", "https://example.com"), events.get(0).params());
        });
    }

    @Test void openUrlObjectFollowsTheUrlPolicy() throws Exception {
        fx(() -> {
            var view = view(StandardLibrary.load(), "root = Button(\"Run\", {type: \"open_url\", url: \"javascript:alert(1)\"})");
            click(view, "Run");
            view.flush();
            assertTrue(urls.isEmpty(), urls::toString);
            assertTrue(events.isEmpty(), events::toString);
        });
    }

    @Test void continueConversationObjectSendsTheLabelWithItsContext() throws Exception {
        fx(() -> {
            var view = view(StandardLibrary.load(),
                    "root = Button(\"Ask\", {type: \"continue_conversation\", context: \"order 42\"})");
            click(view, "Ask");
            view.flush();
            assertEquals(List.of("Ask"), messages);
            assertEquals(Map.of("context", "order 42"), events.get(0).params());
        });
    }

    @Test void paramsTravelWithTheMessage() throws Exception {
        fx(() -> {
            var view = view(StandardLibrary.load(), "root = Button(\"Go\", {type: \"continue_conversation\", params: {step: 2}})");
            click(view, "Go");
            view.flush();
            assertEquals(1, events.size());
            assertEquals("continue_conversation", events.get(0).type());
            assertEquals("Go", events.get(0).humanFriendlyMessage());
            assertEquals(Map.of("step", 2.0), events.get(0).params());
        });
    }

    @Test void anotherTypeReachesTheHostWithItsParams() throws Exception {
        fx(() -> {
            var view = view(StandardLibrary.load(), "root = Button(\"Track\", {type: \"track\", params: {id: \"a\"}})");
            var handled = new ArrayList<Map<String, Object>>();
            view.setActionHandler("track", handled::add);
            click(view, "Track");
            view.flush();
            assertEquals("track", events.get(0).type());
            assertEquals("Track", events.get(0).humanFriendlyMessage());
            assertEquals(List.of(Map.of("id", "a")), handled);
            assertTrue(messages.isEmpty());
        });
    }

    @Test void anObjectCannotPoseAsACustomAction() throws Exception {
        var call = (OpenUIObject) OpenUIValue.Companion.fromJson(
                "{\"description\":\"Copy\",\"params\":{\"type\":\"object\",\"properties\":{\"text\":{\"type\":\"string\"}}}}");
        var library = LibrarySpec.fromJson(StandardLibrary.spec()).extend().action("Copy", call).build().library();
        fx(() -> {
            var view = view(library, "root = Button(\"Copy\", {type: \"Copy\", params: {text: \"x\"}})");
            click(view, "Copy");
            view.flush();
            assertTrue(events.isEmpty(), events::toString);
            assertTrue(messages.isEmpty(), messages::toString);
            assertTrue(view.getErrors().stream().anyMatch(e -> e.getMessage().contains("names a custom action")),
                    view.getErrors()::toString);
        });
    }
}
