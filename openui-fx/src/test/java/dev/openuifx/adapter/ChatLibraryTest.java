package dev.openuifx.adapter;

import dev.openuifx.ChatLibrary;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.ChatComponents;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.ToggleButton;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

class ChatLibraryTest {
    private static final String FIRST = """
            root = Card([sections, next], [{title: "Guide", sourceName: "Docs", url: "https://example.org"}])
            sections = SectionBlock([intro, details])
            intro = SectionItem("intro", "Introduction", [summary])
            summary = TextContent("Overview [1]")
            next = FollowUpBlock([ask])
            ask = FollowUpItem("Show_more?")
            """;
    private static final String SECOND = """
            details = SectionItem("details", "Details", [more])
            more = TextContent("More information")
            """;

    private OpenUIView createView() {
        var view = new OpenUIView(ChatLibrary.load(), ChatComponents.createRegistry());
        new Scene(view);
        return view;
    }

    @Test void catalogAndPromptMatchReactUi0203() throws Exception {
        var names = new HashSet<>(StandardLibrary.load().getComponentNames());
        names.removeAll(Set.of("Stack", "Modal"));
        names.addAll(Set.of("SectionBlock", "SectionItem", "FollowUpBlock", "FollowUpItem"));
        assertEquals(84, names.size());
        assertEquals(names, new HashSet<>(ChatLibrary.load().getComponentNames()));
        assertEquals(names, fx(() -> ChatComponents.createRegistry().all().keySet()));
        String prompt = ChatLibrary.prompt();
        for (String name : names) assertTrue(prompt.contains(name + "("), name);
        // SHA-256 of openuiChatLibrary.prompt(openuiChatPromptOptions), without a trailing newline.
        assertEquals("6afd74690522bcd91cf5ad0965b5f088326bac1a030fcdd4154ae36048bef43c",
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(prompt.getBytes(StandardCharsets.UTF_8))));
    }

    @Test void suggestionsAndSourcesReachHostAfterFinish() throws Exception {
        fx(() -> {
            var view = createView();
            var events = new ArrayList<String>();
            view.setAssistantListener((message, context, form) -> {
                assertNull(context);
                events.add(message);
            });
            view.setUrlOpener(events::add);
            view.push(FIRST);
            view.flush();
            var suggestion = (Button) view.lookup(".openui-follow-up-item");
            assertTrue(suggestion.isDisabled());
            view.push(SECOND);
            view.finish();
            view.flush();
            assertEquals("", view.correctionMessage());
            assertSame(suggestion, view.lookup(".openui-follow-up-item"));
            assertEquals("Show_more?", suggestion.getAccessibleText());
            assertTrue(suggestion.isFocusTraversable());
            suggestion.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER,
                    false, false, false, false));
            view.lookup(".openui-md-citation").fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "",
                    KeyCode.SPACE, false, false, false, false));
            ((Hyperlink) view.lookup(".hyperlink")).fire();
            assertEquals(List.of("Show_more?", "https://example.org", "https://example.org"), events);
        });
    }

    private List<ToggleButton> headers(OpenUIView view) {
        return view.lookupAll(".openui-accordion-trigger").stream().map(ToggleButton.class::cast).toList();
    }

    @Test void streamingSectionsRespectUserSelectionAndFlatMode() throws Exception {
        fx(() -> {
            for (boolean interact : List.of(false, true)) {
                var view = createView();
                view.push(FIRST);
                view.flush();
                var first = headers(view).get(0);
                assertEquals("Introduction", first.getAccessibleText());
                assertTrue(first.isSelected());
                view.push(SECOND);
                view.flush();
                assertSame(first, headers(view).get(0));
                var second = headers(view).get(1);
                assertTrue(second.isSelected());
                if (interact) first.fire();
                view.finish();
                view.flush();
                assertEquals(!interact, first.isSelected());
                assertEquals(interact, second.isSelected());
                view.setText((FIRST + SECOND).replace("[intro, details])", "[intro, details], false)"));
                view.flush();
                assertTrue(headers(view).isEmpty());
                assertEquals(2, view.lookupAll(".openui-accordion-body").stream().filter(n -> n.isVisible()).count());
            }
        });
    }

    @Test void correctionRequestsAnEntryForUnusableOutput() throws Exception {
        fx(() -> {
            var view = createView();
            for (String source : List.of("garbage", "root =", "")) {
                view.push(source);
                view.flush();
                assertEquals("", view.correctionMessage());
                view.finish();
                view.flush();
                assertTrue(view.getErrors().isEmpty());
                assertTrue(view.correctionMessage().startsWith("Fix these errors:\n\n[parser] No entry statement."),
                        view::correctionMessage);
            }
            for (String source : List.of("$a = 1", "a = TextContent(\"hey\")")) {
                view.setText(source);
                view.flush();
                assertTrue(view.getErrors().stream().anyMatch(e -> e.getCode() == com.openui.lang.OpenUIErrorCode.NoRoot));
                assertFalse(view.correctionMessage().contains("No entry statement."));
            }
            view.reset();
            view.flush();
            assertEquals("", view.correctionMessage());
        });
    }

    @Test void scalarDiagnosticsAreOptInUntilFinish() throws Exception {
        fx(() -> {
            var view = createView();
            view.push("root = TextContent(42)");
            view.flush();
            assertTrue(view.getErrors().isEmpty());
            assertEquals("", view.correctionMessage());
            var provisional = view.getStreamingErrors();
            assertTrue(provisional.stream().anyMatch(e -> e.getCode() == com.openui.lang.OpenUIErrorCode.TypeMismatch));
            view.finish();
            view.flush();
            assertTrue(view.getStreamingErrors().isEmpty());
            assertEquals(provisional, view.getErrors());
        });
    }

    @Test void correctionReportsUnknownComponent() throws Exception {
        fx(() -> {
            var view = createView();
            view.setText("root = Card([unknown])\nunknown = ZzzMissingWidget()");
            view.flush();
            assertTrue(view.correctionMessage().startsWith(
                    "Fix these errors:\n\n[parser] \"unknown\": Unknown component \"ZzzMissingWidget\""),
                    view::correctionMessage);
        });
    }

    @Test void correctionIncludesHintsAndParserMetadataOnlyAfterFinish() throws Exception {
        fx(() -> {
            var view = createView();
            view.push("root = Card([a, missing])\na = Card([b])\nb = Card([a])");
            view.flush();
            assertEquals("", view.correctionMessage());
            view.finish();
            view.flush();
            assertEquals("""
                    Fix these errors:

                    [runtime] "a": Reference cycle: a → b → a
                    Hint: Each of these statements needs itself to resolve, so none renders. Break the cycle.

                    [parser] Unresolved reference: missing""", view.correctionMessage());
            view.setText("root = Card([greeting])\ngreeting = TextContent(\"Hel");
            view.flush();
            assertEquals("Fix these errors:\n\n[parser] Incomplete output.", view.correctionMessage());
            view.setText("root = Card([])");
            view.flush();
            assertEquals("", view.correctionMessage());
        });
    }
}
