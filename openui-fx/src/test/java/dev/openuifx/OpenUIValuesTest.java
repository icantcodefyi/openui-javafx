package dev.openuifx;

import com.openui.lang.OpenUIValue;
import dev.openuifx.api.ToolProvider;
import dev.openuifx.components.StandardComponents;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

class OpenUIValuesTest {
    @Test
    void readsSchemasWithoutTheKotlinCompanion() {
        var badge = OpenUIValues.object("""
                {"type":"object","properties":{"text":{"type":"string"}},"required":["text"]}
                """);
        var spec = LibrarySpec.fromJson(StandardLibrary.spec()).extend().add("Badge", badge, "Card.children").build();
        assertTrue(spec.prompt().contains("Badge("));
        assertThrows(IllegalArgumentException.class, () -> OpenUIValues.object("[1, 2]"));
        assertEquals(OpenUIValue.Companion.of(42.0), OpenUIValues.of(42));
        assertEquals(Map.of("a", List.of(1.0, "x", true)), OpenUIValues.toJava(OpenUIValues.fromJson("{\"a\":[1,\"x\",true]}")));
        assertNull(OpenUIValues.toJava(OpenUIValues.fromJson("null")));
    }

    @Test
    void printsNumbersAsJavaScriptDoesInAnyLocale() {
        Locale previous = Locale.getDefault();
        try {
            for (Locale locale : List.of(Locale.US, Locale.GERMANY, Locale.forLanguageTag("ar-SA-u-nu-arab"))) {
                Locale.setDefault(locale);
                assertEquals("7", OpenUIValues.text(7.0));
                assertEquals("7", OpenUIValues.text(7L));
                assertEquals("0.125", OpenUIValues.text(0.125));
                assertEquals("1200.5", OpenUIValues.text(1200.5));
                assertEquals("1e+21", OpenUIValues.text(1e21));
                assertEquals("0", OpenUIValues.text(-0.0));
                assertEquals("NaN", OpenUIValues.text(Double.NaN));
                assertEquals("Straße", OpenUIValues.text("Straße"));
                assertEquals("true", OpenUIValues.text(true));
                assertEquals("null", OpenUIValues.text(null));
                assertEquals("[1,2.5]", OpenUIValues.text(List.of(1.0, 2.5)));
            }
        } finally {
            Locale.setDefault(previous);
        }
    }

    @Test
    void readsWholeNumbers() {
        assertEquals(7L, OpenUIValues.wholeNumber(7.0));
        assertEquals(-3L, OpenUIValues.wholeNumber(-3.0));
        assertEquals(9007199254740992L, OpenUIValues.wholeNumber(9007199254740992.0));
        assertNull(OpenUIValues.wholeNumber(7.5));
        assertNull(OpenUIValues.wholeNumber(1e300));
        assertNull(OpenUIValues.wholeNumber(Double.NaN));
        assertNull(OpenUIValues.wholeNumber("7"));
        assertNull(OpenUIValues.wholeNumber(null));
    }

    @Test
    void toolArgumentsAndStateKeepTheirTypeAndPrintWhole() throws Exception {
        var calls = new ArrayList<Map<String, Object>>();
        var state = fx(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            view.setToolProvider(ToolProvider.of(Map.of("ticket", args -> {
                calls.add(args);
                return CompletableFuture.completedFuture(Map.of());
            })));
            view.setText("$x = 0\nq = Query(\"ticket\", {id: 7}, {})\nroot = TextContent(\"x\")");
            view.flush();
            return view.getState();
        });
        // Numbers stay Double, as documented, so a host's casts and equality checks keep working.
        assertEquals(0.0, state.get("$x"));
        assertEquals(7.0, calls.get(0).get("id"));
        assertEquals("/tickets/7", "/tickets/" + OpenUIValues.text(calls.get(0).get("id")));
        assertEquals(7L, OpenUIValues.wholeNumber(calls.get(0).get("id")));
    }

    @Test
    void correctionListsTheAvailableComponentsOnce() throws Exception {
        String message = fx(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            view.setText("root = Stack([Nope(\"x\"), TextContent(\"ok\")])");
            view.flush();
            return view.correctionMessage();
        });
        assertTrue(message.contains("Unknown component \"Nope\""), message);
        assertEquals(1, message.split("TextContent", -1).length - 1, message);
        assertFalse(message.contains("Hint: Available components"), message);
    }
}
