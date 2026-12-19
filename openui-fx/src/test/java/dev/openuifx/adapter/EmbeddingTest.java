package dev.openuifx.adapter;

import dev.openuifx.api.ActionEvent;
import dev.openuifx.api.AssistantListener;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.Test;

import java.util.*;
import java.util.function.Consumer;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

class EmbeddingTest {
    @Test void restoredEditsSurviveFirstPushAndResetUsesDeclaredDefault() throws Exception {
        fx(() -> {
            try (var app = new FxHarness()) {
                var view = app.view;
                var frames = new ArrayList<Map<String, Object>>();
                Consumer<Map<String, Object>> save = frames::add;
                view.addStateListener(save);
                var contact = new HashMap<String, Object>();
                contact.put("city", Map.of("componentType", "input", "value", "Paris"));
                view.setState(Map.of("$name", "Ada", "contact", contact));
                contact.clear();
                view.push("""
                        root = Stack([name, Form("contact", [city]), change, undo])
                        name = Input("name", "Name", $name)
                        city = Input("city", "City")
                        $name = "Guest"
                        change = Button("Change", Action([@Set($name, "Sam")]))
                        undo = Button("Undo", Action([@Reset($name)]))
                        """);
                view.finish();
                view.flush();
                assertEquals("Ada", ((TextField) app.find("name")).getText());
                assertEquals("Paris", ((TextField) app.find("city")).getText());
                app.type("name", "Jill");
                view.flush();
                app.click("change");
                view.flush();
                app.click("undo");
                view.flush();
                view.setState(Map.of("$name", "Guest"));
                view.flush();
                assertEquals(List.of("Jill", "Sam", "Guest"),
                        frames.stream().map(frame -> frame.get("$name")).toList());
                assertThrows(UnsupportedOperationException.class, frames.get(0)::clear);
                view.removeStateListener(save);
                view.setState(Map.of("$name", "Alex"));
                view.flush();
                assertEquals("Alex", ((TextField) app.find("name")).getText());
                assertEquals(frames.get(0).get("contact"), view.getState().get("contact"));
                view.push("root = Text(\"fresh\")");
                view.flush();
                assertTrue(view.getState().isEmpty());
                assertEquals(3, frames.size());
            }
        });
    }

    @SuppressWarnings("deprecation") // Verify that legacy setters still replace only the main callback.
    @Test void addedCallbacksSurviveDefaultReplacementAndCanBeRemoved() throws Exception {
        fx(() -> {
            try (var app = new FxHarness()) {
                var view = app.view;
                var log = new ArrayList<String>();
                Consumer<ActionEvent> action = e -> log.add(e.type());
                AssistantListener assistant = (message, context, form) -> log.add(message);
                Consumer<String> opener = log::add;
                view.addActionListener(action);
                view.addAssistantListener(assistant);
                view.addUrlOpener(opener);
                view.setActionListener(e -> fail("replaced action listener"));
                view.setAssistantListener((m, c, f) -> fail("replaced assistant listener"));
                view.setUrlOpener(url -> fail("replaced URL opener"));
                view.setActionListener(e -> log.add("event"));
                view.setAssistantListener((m, c, f) -> log.add("message"));
                view.setUrlOpener(url -> log.add("url"));
                app.load("""
                        root = Stack([go])
                        go = Button("Go", Action([@ToAssistant("Hi"), @OpenUrl("https://example.org")]))
                        """);
                app.click("go");
                assertEquals(2, app.events.size());
                assertEquals(List.of("event", "continue_conversation", "message", "Hi",
                        "event", "open_url", "url", "https://example.org"), log);
                log.clear();
                view.removeActionListener(action);
                view.removeAssistantListener(assistant);
                view.removeUrlOpener(opener);
                app.click("go");
                assertEquals(List.of("event", "message", "event", "url"), log);
            }
        });
    }

    @Test void patchesWaitForCompleteSourceAndAreDiscardedOnReplacement() throws Exception {
        fx(() -> {
            try (var app = new FxHarness()) {
                var view = app.view;
                String prefix = "root = Stack([title, tail])\ntitle = Text(\"par";
                view.push(prefix);
                view.applyPatch("title = Text(\"first\")");
                view.flush();
                assertTrue(view.isStreaming());
                assertEquals(prefix, view.getText());
                view.applyPatch("title = Text(\"second\")");
                view.push("tial\")\ntail = Text(\"end\")");
                view.finish();
                view.flush();
                assertFalse(view.isStreaming());
                assertTrue(view.getText().contains("second"));
                app.find("tail");
                view.push(prefix);
                view.applyPatch("root = Text(\"obsolete\")");
                view.flush();
                app.load("root = Text(\"replacement\")");
                view.push("root = Text(\"new\")");
                view.finish();
                view.flush();
                assertEquals("root = Text(\"new\")", view.getText());
            }
        });
    }
}
