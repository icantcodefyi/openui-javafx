package dev.openuifx;

import com.openui.lang.OpenUIValue;
import dev.openuifx.api.ToolProvider;
import dev.openuifx.components.StandardComponents;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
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
        // The message names the JSON type as JavaScript's typeof does.
        for (var json : Map.of("[1, 2]", "object", "null", "object", "\"a\"", "string", "-1.5e3", "number", "false", "boolean")
                .entrySet()) {
            var thrown = assertThrows(IllegalArgumentException.class, () -> OpenUIValues.object(json.getKey()));
            assertEquals("Expected a JSON object, got " + json.getValue(), thrown.getMessage());
        }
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
        // A long the double cannot hold is not rounded to its neighbour 2^53.
        assertEquals(9007199254740992L, OpenUIValues.wholeNumber(9007199254740992L));
        assertEquals(-9007199254740992L, OpenUIValues.wholeNumber(-9007199254740992L));
        assertNull(OpenUIValues.wholeNumber(9007199254740993L));
        assertNull(OpenUIValues.wholeNumber(-9007199254740993L));
        assertNull(OpenUIValues.wholeNumber(Long.MAX_VALUE));
        assertNull(OpenUIValues.wholeNumber(Long.MIN_VALUE));
        assertEquals(42L, OpenUIValues.wholeNumber(42));
        assertEquals(42L, OpenUIValues.wholeNumber(new java.math.BigDecimal("42.000")));
        assertNull(OpenUIValues.wholeNumber(new java.math.BigDecimal("42.5")));
        assertNull(OpenUIValues.wholeNumber(new java.math.BigInteger("9007199254740993")));
        assertEquals(9007199254740992L, OpenUIValues.wholeNumber(new java.math.BigInteger("9007199254740992")));
    }

    @Test
    void typedGettersReadIdsAndRejectFractions() {
        assertEquals(1L, OpenUIValues.asLong(1.0));
        assertEquals(-3L, OpenUIValues.asLong(-3.0));
        assertEquals(42L, OpenUIValues.asLong(42));
        assertEquals(9007199254740992L, OpenUIValues.asLong(9007199254740992.0));
        assertNull(OpenUIValues.asLong(null));
        assertEquals("Expected a whole number, got 1.5",
                assertThrows(IllegalArgumentException.class, () -> OpenUIValues.asLong(1.5)).getMessage());
        assertEquals("Expected a whole number, got \"7\" (a string)",
                assertThrows(IllegalArgumentException.class, () -> OpenUIValues.asLong("7")).getMessage());
        assertThrows(IllegalArgumentException.class, () -> OpenUIValues.asLong(true));
        assertThrows(IllegalArgumentException.class, () -> OpenUIValues.asLong(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> OpenUIValues.asLong(1e300));
        assertThrows(IllegalArgumentException.class, () -> OpenUIValues.asLong(9007199254740993L));

        assertEquals(7, OpenUIValues.asInt(7.0));
        assertEquals(Integer.MIN_VALUE, OpenUIValues.asInt((double) Integer.MIN_VALUE));
        assertNull(OpenUIValues.asInt(null));
        assertThrows(IllegalArgumentException.class, () -> OpenUIValues.asInt(0.5));
        assertEquals("Expected a whole number that fits in an int, got 3000000000",
                assertThrows(IllegalArgumentException.class, () -> OpenUIValues.asInt(3e9)).getMessage());

        assertEquals("7", OpenUIValues.asString(7.0));
        assertEquals("1.5", OpenUIValues.asString(1.5));
        assertEquals("Bob", OpenUIValues.asString("Bob"));
        assertEquals("true", OpenUIValues.asString(true));
        assertNull(OpenUIValues.asString(null));
    }

    @Test
    void printsTheShortestDigitsThatReadBack() {
        // Values from Node's String(d). Where two decimals of the same length read back, JavaScript takes
        // the closer one; lang-core 1.3.0's numToStr takes the nearest at each length and prints the first
        // three with 17 digits, as Java 17's Double.toString can.
        var expected = new LinkedHashMap<Double, String>();
        expected.put(1 / 16777216d, "5.960464477539063e-8");
        expected.put(Math.pow(2, -44), "5.684341886080802e-14");
        expected.put(Math.pow(2, -1023), "1.1125369292536007e-308");
        expected.put(Math.pow(2, 60), "1152921504606847000");
        expected.put(5e-324, "5e-324");
        expected.put(Double.MAX_VALUE, "1.7976931348623157e+308");
        expected.put(0.1 + 0.2, "0.30000000000000004");
        expected.put(123e-20, "1.23e-18");
        expected.put(0.000001, "0.000001");
        expected.put(1e-7, "1e-7");
        expected.put(1e21, "1e+21");
        expected.put(123456789012345680000d, "123456789012345680000");
        expected.put(-1.5, "-1.5");
        expected.forEach((value, text) -> assertEquals(text, OpenUIValues.text(value), String.valueOf(value)));
        var random = new Random(11);
        for (int i = 0; i < 20_000; i++) {
            double d = Double.longBitsToDouble(random.nextLong());
            if (Double.isNaN(d) || Double.isInfinite(d)) continue;
            String text = OpenUIValues.text(d);
            assertEquals(d, Double.parseDouble(text), text);
        }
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
    void aQueryArgumentFromStateBuildsAnIdWithoutTheFraction() throws Exception {
        var ids = new ArrayList<String>();
        fx(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            view.setToolProvider(ToolProvider.of(Map.of("getUser", args -> {
                ids.add("user" + OpenUIValues.asLong(args.get("id")));
                ids.add("user" + OpenUIValues.asString(args.get("id")));
                return CompletableFuture.completedFuture(Map.of());
            })));
            view.setText("$id = 1\nu = Query(\"getUser\", {id: $id}, {})\nroot = TextContent(\"x\")");
            view.flush();
            return null;
        });
        assertEquals(List.of("user1", "user1"), ids);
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
