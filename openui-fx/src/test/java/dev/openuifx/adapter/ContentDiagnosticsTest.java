package dev.openuifx.adapter;

import com.openui.lang.OpenUIErrorCode;
import org.junit.jupiter.api.*;

import java.util.*;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

/** Embedders can tell an unusable reply from a legitimately empty one without parsing it themselves. */
class ContentDiagnosticsTest {
    private FxHarness app;

    @BeforeEach void mount() throws Exception { app = fx(FxHarness::new); }
    @AfterEach void unmount() throws Exception { fx(app::close); }

    @Test void unusableRepliesHaveNoContentAndNameTheirReferences() throws Exception {
        fx(() -> {
            expect("root = Stack([missing])", List.of("missing"), false);
            expect("root = Stack([root])", List.of("root"), false);
            expect("garbage", List.of(), false);
            expect("root = Stack([Card(\"Fares\", [b, a])])", List.of("a", "b"), true);
        });
    }

    // §2.3: a reference that closes a cycle is unresolved at that point, in the parse metadata and not
    // the error list (fixture evaluation/003-ref-cycle). getCyclicReferences() names the whole cycle.
    @Test void aReferenceThatClosesACycleIsUnresolvedAndNotAnError() throws Exception {
        fx(() -> {
            app.load("""
                    root = Stack([a])
                    a = Card("A", [b])
                    b = Card("B", [a])
                    """);
            assertEquals(List.of("a"), app.view.getUnresolvedReferences());
            assertEquals(List.of(), app.view.getErrors());
            assertEquals(List.of("a", "b"), app.view.getCyclicReferences());

            app.load("""
                    root = Stack([a, missing])
                    a = Stack([b])
                    b = Stack([a])
                    """);
            assertEquals(List.of("a", "missing"), app.view.getUnresolvedReferences());
            assertEquals(List.of("a", "b"), app.view.getCyclicReferences(), "missing is on no cycle");
            assertEquals(List.of(), app.view.getErrors());

            app.load("root = Stack([root])");
            assertEquals(List.of("root"), app.view.getUnresolvedReferences());
            assertEquals(List.of("root"), app.view.getCyclicReferences());
            assertEquals(List.of(), app.view.getErrors());

            // The reference that closes the cycle is left out of the computed array, so the count is 1.
            app.load("root = Stack([t])\nt = Text(\"\" + @Count([root, 1]) + @Count([t, null]))");
            assertEquals("11", ((javafx.scene.control.Label) app.find("t")).getText());
            assertEquals(List.of("root", "t"), app.view.getUnresolvedReferences());
            assertEquals(List.of("root", "t"), app.view.getCyclicReferences());
            assertEquals(List.of(), app.view.getErrors());

            // An orphan that lists root is not on the way from the entry, so it closes no cycle.
            app.load("root = Card([TextContent(\"steps\")])\nunused = [root, 1]\n");
            assertEquals(List.of(), app.view.getUnresolvedReferences());
            assertEquals(List.of(), app.view.getCyclicReferences());

            // With no root statement the fallback entry closes a cycle on itself in the same way (§2.2).
            app.load("page = Stack([t])\nt = Text(\"\" + @Count([page, 1]))");
            assertEquals("1", ((javafx.scene.control.Label) app.find("t")).getText());
            assertEquals(List.of("page", "t"), app.view.getUnresolvedReferences());
            assertEquals(List.of("page", "t"), app.view.getCyclicReferences());
            assertEquals(List.of(OpenUIErrorCode.NoRoot), app.view.getErrors().stream().map(e -> e.getCode()).toList(),
                    "Only the fallback entry's warning");

            // Object keys, members and named calls are not references.
            app.load("""
                    root = Stack([a])
                    a = Stack([b])
                    b = Text(c.a)
                    c = {a: "x"}
                    """);
            assertTrue(app.view.getCyclicReferences().isEmpty(), app.view.getCyclicReferences()::toString);

            app.load("root = Stack([Text(\"Hi\")])");
            assertTrue(app.view.getCyclicReferences().isEmpty());
            assertTrue(app.view.getUnresolvedReferences().isEmpty());
            assertTrue(app.view.getErrors().isEmpty(), app.view.getErrors()::toString);
        });
    }

    @Test void cyclesAreClassifiedWhenTheStreamEnds() throws Exception {
        fx(() -> {
            app.view.push("root = Stack([a])\na = Stack([b])\nb = Stack([a])\n");
            app.view.flush();
            assertTrue(app.view.isStreaming());
            assertTrue(app.view.getCyclicReferences().isEmpty());
            assertEquals(List.of("a"), app.view.getUnresolvedReferences());
            app.view.finish();
            app.view.flush();
            assertEquals(List.of("a"), app.view.getUnresolvedReferences());
            assertEquals(List.of("a", "b"), app.view.getCyclicReferences());
            assertEquals(List.of(), app.view.getErrors());
        });
    }

    @Test void emptyAndRenderableRepliesAreDistinguished() throws Exception {
        fx(() -> {
            expect("root = Stack([])", List.of(), false);
            expect("root = Stack([Text(\"Hi\")])", List.of(), true);
            expect("root = Stack([Text(\"   \")])", List.of(), false);
            expect("root = Stack([Metric(\"Count\", 0)])", List.of(), true);
            expect("root = Stack([Button(\"Go\")])", List.of(), true);
        });
    }

    @Test void incompleteTracksTheStreamAndPropertiesNotify() throws Exception {
        fx(() -> {
            var changes = new ArrayList<String>();
            app.view.contentProperty().addListener((obs, was, now) -> changes.add("content " + now));
            app.view.unresolvedReferencesProperty().addListener((obs, was, now) -> changes.add("unresolved " + now));
            app.view.push("root = Stack([greeting])\ngreeting = Text(\"Hel");
            app.view.flush();
            assertTrue(app.view.isIncomplete());
            app.view.push("lo\")\n");
            app.view.finish();
            app.view.flush();
            assertFalse(app.view.isIncomplete());
            assertTrue(app.view.hasContent());
            assertTrue(app.view.getUnresolvedReferences().isEmpty());

            // A reply cut off mid-call still renders what arrived, and stays marked incomplete.
            app.view.push("root = Stack([greeting])\ngreeting = Text(\"Hel");
            app.view.finish();
            app.view.flush();
            assertTrue(app.view.isIncomplete());
            assertTrue(app.view.hasContent());
            app.view.reset();
            app.view.flush();
            assertFalse(app.view.hasContent());
            assertTrue(changes.contains("content true"), changes::toString);
            assertTrue(changes.contains("content false"), changes::toString);
            assertThrows(UnsupportedOperationException.class, () -> app.view.getUnresolvedReferences().add("x"));
        });
    }

    private void expect(String program, List<String> unresolved, boolean content) {
        app.load(program);
        assertEquals(unresolved, app.view.getUnresolvedReferences(), program);
        assertEquals(content, app.view.hasContent(), program);
        assertFalse(app.view.isIncomplete(), program);
    }
}
