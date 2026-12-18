package dev.openuifx.adapter;

import dev.openuifx.OpenUIMessage;
import dev.openuifx.OpenUIView;
import dev.openuifx.ResponseBundle;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.scene.Scene;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

/** The view shows exactly the program {@link OpenUIMessage} and {@link ResponseBundle} decode. */
class ResponseEnvelopeTest {
    private static final String RETRY = "$stale = \"LEAKED\"\nroot = Stack([TextContent(\"Old\")])\n"
            + "]]>openui:content\nroot = Stack([TextContent(\"New\")])\n]]>openui:context\n{\"ctx\":1}\n]]>openui:end";

    private static final List<String> MESSAGES = List.of(
            RETRY,
            "root = Stack([TextContent(\"Plain\")])\n]]>openui:context\n{\"ctx\":1}\n]]>openui:end",
            "root = Stack([TextContent(\"Plain\")])\n]]>openui:end",
            "]]>openui:content\nroot = Stack([TextContent(\"A\")])\n]]>openui:content?name=x\nroot = Stack([TextContent(\"B\")])\n]]>openui:end",
            "root = Stack([TextContent(\"Cut]]>openui:content\nroot = Stack([TextContent(\"Retry\")])\n]]>openui:end",
            "root = Stack([\n  TextContent(\"Lines\")\n]\n)\n]]>openui:context\nraw text\n]]>openui:end",
            "]]>openui:content\r\nroot = Stack([TextContent(\"CRLF\")])\r\n]]>openui:context\r\n{}\r\n]]>openui:end\r\n",
            "root = Stack([TextContent(\"]]>openui:end\")])\n]]>openui:end");

    private static OpenUIView view() {
        var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
        new Scene(view);
        return view;
    }

    private static String expected(String raw) { return ResponseBundle.parse(raw, false).program(); }

    @Test void storedMessageUsesLatestContentWithoutTrailers() throws Exception {
        fx(() -> {
            var view = view();
            view.setText(RETRY);
            view.flush();
            assertEquals(OpenUIMessage.parse(RETRY, false).content(), view.getText());
            assertEquals("root = Stack([TextContent(\"New\")])", view.getText());
            assertFalse(view.getState().containsKey("$stale"), view.getState()::toString);
            assertTrue(view.getErrors().isEmpty(), view.getErrors()::toString);
            for (String raw : MESSAGES) {
                view.setText(raw);
                view.flush();
                assertEquals(expected(raw), view.getText(), raw);
                assertTrue(view.getErrors().isEmpty(), () -> raw + " " + view.getErrors());
            }
        });
    }

    @Test void streamedMessageConvergesAndNeverShowsTrailers() throws Exception {
        fx(() -> {
            for (String raw : MESSAGES) {
                for (int step : List.of(1, 3, 7)) {
                    var view = view();
                    for (int i = 0; i < raw.length(); i += step) {
                        String prefix = raw.substring(0, Math.min(raw.length(), i + step));
                        view.push(raw.substring(i, Math.min(raw.length(), i + step)));
                        view.flush();
                        String text = view.getText();
                        String decoded = ResponseBundle.parse(prefix, true).program();
                        // A held marker line may keep the line break before it.
                        assertEquals(decoded.stripTrailing(), text.stripTrailing(), () -> "prefix " + prefix);
                        assertFalse(text.contains("openui:context") || text.contains("ctx") || text.contains("raw text"),
                                () -> "trailer shown for " + prefix);
                        assertFalse(view.getState().containsKey("$stale") && prefix.contains("]]>openui:content\n"),
                                () -> "stale state for " + prefix);
                    }
                    view.finish();
                    view.flush();
                    assertEquals(expected(raw), view.getText(), raw);
                    assertTrue(view.getErrors().isEmpty(), () -> raw + " " + view.getErrors());
                }
            }
        });
    }
    /** A retry section replaces the answer: what the user typed into the abandoned form goes with it. */
    @Test void retryDropsDraftsTypedIntoTheAbandonedAnswer() throws Exception {
        fx(() -> {
            var view = view();
            view.push("root = Form(\"f\", Buttons([]), [city])\ncity = Input(\"city\", \"City\", \"text\")\n");
            view.flush();
            assertTrue(view.isStreaming());
            var field = (TextField) view.lookup(".openui-input");
            field.setText("Paris");
            view.flush();
            assertTrue(view.getState().toString().contains("Paris"), view.getState()::toString);
            view.push("]]>openui:content\nroot = Card([TextContent(\"Only text\")])\n");
            view.flush();
            assertFalse(view.getState().containsKey("f"), view.getState()::toString);
            view.finish();
            view.flush();
            assertNull(view.lookup(".openui-input"));
            assertTrue(view.getState().isEmpty(), view.getState()::toString);
        });
    }

    /** The same form growing as it streams keeps what the user typed. */
    @Test void draftsSurviveTheSameFormGrowing() throws Exception {
        fx(() -> {
            var view = view();
            view.push("root = Form(\"f\", Buttons([]), [city, note])\ncity = Input(\"city\", \"City\", \"text\")\n");
            view.flush();
            var field = (TextField) view.lookup(".openui-input");
            field.setText("Paris");
            view.flush();
            view.push("note = Input(\"note\", \"Note\", \"text\")\n");
            view.flush();
            view.finish();
            view.flush();
            assertEquals("Paris", ((Map<?, ?>) ((Map<?, ?>) view.getState().get("f")).get("city")).get("value"),
                    view.getState()::toString);
        });
    }
}
