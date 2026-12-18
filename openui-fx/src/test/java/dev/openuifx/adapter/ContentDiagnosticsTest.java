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
            expect("root = Stack([root])", List.of(), false);
            expect("garbage", List.of(), false);
            expect("root = Stack([Card(\"Fares\", [b, a])])", List.of("a", "b"), true);
        });
    }

    @Test void definedNamesInACycleAreReportedAsCycleNotUnresolved() throws Exception {
        fx(() -> {
            app.load("""
                    root = Stack([a, missing])
                    a = Stack([b])
                    b = Stack([a])
                    """);
            assertEquals(List.of("missing"), app.view.getUnresolvedReferences(), "a is defined");
            assertEquals(List.of("a", "b"), app.view.getCyclicReferences());
            var cycles = app.view.getErrors().stream()
                    .filter(e -> e.getMessage().startsWith("Reference cycle")).toList();
            assertEquals(1, cycles.size(), app.view.getErrors()::toString);
            assertEquals("Reference cycle: a → b → a", cycles.get(0).getMessage());
            assertEquals(OpenUIErrorCode.RuntimeError, cycles.get(0).getCode());
            assertEquals("a", cycles.get(0).getStatementId());

            app.load("root = Stack([root])");
            assertEquals(List.of(), app.view.getUnresolvedReferences());
            assertEquals(List.of("root"), app.view.getCyclicReferences());
            assertTrue(app.view.getErrors().stream().anyMatch(e -> e.getMessage().equals("Reference cycle: root → root")),
                    app.view.getErrors()::toString);

            // §2.3: the reference that closes the cycle is left out of the computed array, so the count is 1.
            // The cycle is still reported, as for a cycle that leaves nothing to render.
            app.load("root = Stack([t])\nt = Text(\"\" + @Count([root, 1]) + @Count([t, null]))");
            assertEquals("11", ((javafx.scene.control.Label) app.find("t")).getText());
            assertEquals(List.of(), app.view.getUnresolvedReferences());
            assertEquals(List.of("root", "t"), app.view.getCyclicReferences());
            assertEquals(List.of("Reference cycle: root → t → root"), app.view.getErrors().stream()
                    .map(e -> e.getMessage()).filter(m -> m.startsWith("Reference cycle")).toList());

            // An orphan that lists root is not on the way from the entry, so it closes no cycle (§2.3).
            app.load("root = Card([TextContent(\"steps\")])\nunused = [root, 1]\n");
            assertEquals(List.of(), app.view.getUnresolvedReferences());
            assertEquals(List.of(), app.view.getCyclicReferences());

            // With no root statement the fallback entry closes a cycle on itself in the same way (§2.2).
            app.load("page = Stack([t])\nt = Text(\"\" + @Count([page, 1]))");
            assertEquals("1", ((javafx.scene.control.Label) app.find("t")).getText());
            assertEquals(List.of("page", "t"), app.view.getCyclicReferences());
            assertEquals(List.of("Reference cycle: page → t → page"), app.view.getErrors().stream()
                    .map(e -> e.getMessage()).filter(m -> m.startsWith("Reference cycle")).toList());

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
            assertTrue(app.view.getErrors().isEmpty(), app.view.getErrors()::toString);
        });
    }

    @Test void cyclesStayUnresolvedWhileStreaming() throws Exception {
        fx(() -> {
            app.view.push("root = Stack([a])\na = Stack([b])\nb = Stack([a])\n");
            app.view.flush();
            assertTrue(app.view.isStreaming());
            assertTrue(app.view.getCyclicReferences().isEmpty());
            assertEquals(List.of("a"), app.view.getUnresolvedReferences());
            app.view.finish();
            app.view.flush();
            assertEquals(List.of(), app.view.getUnresolvedReferences());
            assertEquals(List.of("a", "b"), app.view.getCyclicReferences());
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
