package dev.openuifx.adapter;

import com.openui.lang.OpenUIObject;
import com.openui.lang.OpenUIValue;
import dev.openuifx.LibrarySpec;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

/** Library functions and actions registered from Java, called with and without {@code @}. */
class CustomCallsTest {
    private static final LibrarySpec SPEC = LibrarySpec.fromJson(StandardLibrary.spec()).extend()
            .function("Double", json("{\"params\":{\"properties\":{\"n\":{\"type\":\"number\"}},\"required\":[\"n\"]},"
                    + "\"returns\":{\"type\":\"number\"},\"description\":\"Twice n\"}"))
            .action("Notify", json("{\"params\":{\"properties\":{\"msg\":{\"type\":\"string\"}},\"required\":[\"msg\"]},"
                    + "\"description\":\"Shows a notice\"}"))
            .build();

    private static OpenUIObject json(String text) { return (OpenUIObject) OpenUIValue.Companion.fromJson(text); }

    private static OpenUIView view(String source) {
        var library = SPEC.library(Map.of("Double", args -> OpenUIValue.Companion.of(args.get("n").numberOrNull() * 2)));
        var view = new OpenUIView(library, StandardComponents.createRegistry());
        new Scene(view);
        view.setText(source);
        view.flush();
        return view;
    }

    private static List<String> click(OpenUIView view) {
        var sent = new ArrayList<String>();
        view.addAssistantListener((message, context, form) -> sent.add(message));
        ((Button) view.lookup(".button")).fire();
        view.flush();
        return sent;
    }

    @Test void javaRegisteredFunctionRuns() throws Exception {
        fx(() -> assertEquals(List.of("v42"), click(view("root = Button(\"v\" + @Double(21))"))));
    }

    @Test void libraryRejectsAnUndeclaredImplementation() {
        var error = assertThrows(IllegalArgumentException.class,
                () -> SPEC.library(Map.of("Triple", args -> OpenUIValue.Companion.getNULL())));
        assertTrue(error.getMessage().contains("Triple"), error.getMessage());
    }

    // §1.5: built-ins and custom functions need the @, and only Action works without it. A bare call
    // to a library function or action is the reference to its name and loses its arguments, as a bare
    // built-in does. lang-core 1.3.0 runs both (docs/spec-compatibility.md).
    @Test void bareLibraryCallsLoseTheirArguments() throws Exception {
        fx(() -> {
            assertTrue(texts(view("root = Card([TextContent(\"n\" + @Double(5))])")).contains("n10"));
            var bare = view("root = Card([TextContent(\"n\" + Double(5))])");
            assertTrue(texts(bare).contains("n"), texts(bare)::toString);
            assertEquals(List.of("Double"), bare.getUnresolvedReferences());
            assertEquals(List.of("v42"), click(view("a = [@Double(21), 9]\nroot = Button(\"v\" + a[0])")));
            assertEquals(List.of("v9"), click(view("a = [Double(21), 9]\nroot = Button(\"v\" + a[0])")));
            var notices = new ArrayList<Map<String, Object>>();
            for (String action : List.of("Notify(\"hi\")", "@Notify(\"hi\")")) {
                var view = view("root = Button(\"Go\", " + action + ")");
                view.setActionHandler("Notify", notices::add);
                click(view);
            }
            assertEquals(List.of(Map.of("msg", "hi")), notices);
        });
    }

    private static List<String> texts(OpenUIView view) {
        var out = new ArrayList<String>();
        collect(view, out);
        return out;
    }

    private static void collect(javafx.scene.Node node, List<String> out) {
        if (node instanceof javafx.scene.control.Labeled l) out.add(l.getText());
        if (node instanceof javafx.scene.text.Text t) out.add(t.getText());
        if (node instanceof javafx.scene.Parent p) for (var child : p.getChildrenUnmodifiable()) collect(child, out);
    }
}
