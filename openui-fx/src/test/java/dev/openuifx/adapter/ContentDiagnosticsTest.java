package dev.openuifx.adapter;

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
