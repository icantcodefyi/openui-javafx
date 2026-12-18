package dev.openuifx.adapter;

import dev.openuifx.ChatLibrary;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.ChatComponents;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;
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

    @Test void catalogAndPromptMatchReactUi0206() throws Exception {
        var names = new HashSet<>(StandardLibrary.load().getComponentNames());
        names.removeAll(Set.of("Stack", "Modal"));
        names.addAll(Set.of("SectionBlock", "SectionItem", "FollowUpBlock", "FollowUpItem"));
        assertEquals(84, names.size());
        assertEquals(names, new HashSet<>(ChatLibrary.load().getComponentNames()));
        assertEquals(names, fx(() -> ChatComponents.createRegistry().all().keySet()));
        String prompt = ChatLibrary.prompt();
        for (String name : names) assertTrue(prompt.contains(name + "("), name);
        // SHA-256 of openuiChatLibrary.prompt(openuiChatPromptOptions), without a trailing newline.
        assertEquals("b83dfa13f9417fbdd26dcd28764746805c452bc2ad7953f0309de3c4ccb0ff19",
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

    @Test void citationsBelowTheViewportAreWired() throws Exception {
        var opened = new ArrayList<String>();
        var view = fx(() -> new OpenUIView(ChatLibrary.load(), ChatComponents.createRegistry()));
        var scroll = fx(() -> new ScrollPane(view));
        var stage = fx(() -> {
            scroll.setFitToWidth(true);
            var window = new Stage();
            window.setScene(new Scene(scroll, 600, 260));
            window.show();
            view.setUrlOpener(opened::add);
            var source = new StringBuilder("root = Card([");
            for (int i = 0; i < 30; i++) source.append(i == 0 ? "" : ", ").append("t").append(i);
            source.append("], srcs)\n");
            for (int i = 0; i < 29; i++) source.append("t").append(i).append(" = TextContent(\"Paragraph ").append(i).append("\")\n");
            source.append("t29 = TextContent(\"Bottom citation [1]\")\n");
            view.push(source.toString());
            view.flush();
            layout(window);
            return window;
        });
        fx(() -> {
            layout(stage);
            assertNull(view.lookup(".openui-md-citation"), "the bottom paragraph is outside the viewport");
            view.push("srcs = [{title: \"Ref\", sourceName: \"Wiki\", url: \"https://example.com/streamref\"}]\n");
            view.finish();
            view.flush();
            layout(stage);
        });
        fx(() -> {
            scroll.setVvalue(scroll.getVmax());
            layout(stage);
        });
        fx(() -> {
            layout(stage);
            var cite = (Label) view.lookup(".openui-md-citation");
            assertNotNull(cite);
            assertTrue(cite.isFocusTraversable());
            cite.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 0, 0, 0, 0, MouseButton.PRIMARY, 1,
                    false, false, false, false, true, false, false, true, false, false, null));
            assertEquals(List.of("https://example.com/streamref"), opened);
            stage.close();
        });
    }

    private static void layout(Stage stage) {
        stage.getScene().getRoot().applyCss();
        stage.getScene().getRoot().layout();
    }

    @Test void partialSourcesAndFollowUpsStayInert() throws Exception {
        fx(() -> {
            var view = createView();
            view.setActionListener(event -> fail(event.toString()));
            view.push("root = Card([secs, fups], [{title: \"Docs\"");
            view.flush();
            var link = (Hyperlink) view.lookup(".openui-md-link");
            assertEquals("[1] Docs", link.getText());
            assertTrue(link.isDisabled());
            view.reset();
            view.push("root = Card([TextContent(\"See [1]\")], [{title: \"Ref\", sourceName: \"Web\", url: \"https://example.com/part");
            view.flush();
            view.finish();
            view.flush();
            link = (Hyperlink) view.lookup(".openui-md-link");
            link.fire();
            assertTrue(link.isDisabled());
            assertFalse(view.lookup(".openui-md-citation").isFocusTraversable());
            view.setText("root = Card([FollowUpBlock([FollowUpItem(\"Show more");
            view.flush();
            var suggestion = (Button) view.lookup(".openui-follow-up-item");
            suggestion.fire();
            assertTrue(suggestion.isDisabled());
        });
    }

    @Test void sectionSelectionSurvivesCompletingAReference() throws Exception {
        fx(() -> {
            for (boolean interact : List.of(false, true)) {
                var view = createView();
                view.push("""
                        root = Card([secs])
                        secs = SectionBlock([s1, s2])
                        s1 = SectionItem("one", "First", [TextContent("Body 1")])
                        s2 = SectionItem(v2, "Second", [TextContent("Body 2")])
                        v2 = "tw""");
                view.flush();
                assertEquals(List.of(false, true), headers(view).stream().map(ToggleButton::isSelected).toList());
                if (interact) headers(view).get(0).fire();
                view.push("o\"");
                view.flush();
                assertEquals(List.of(interact, true), headers(view).stream().map(ToggleButton::isSelected).toList());
                view.finish();
                view.flush();
                assertEquals(List.of(true, interact), headers(view).stream().map(ToggleButton::isSelected).toList());
            }
        });
    }

    @Test void correctionExplainsUnusableFinalText() throws Exception {
        fx(() -> {
            var view = new OpenUIView(StandardLibrary.load(), dev.openuifx.components.StandardComponents.createRegistry());
            for (String source : List.of("garbage", "root =", "Sorry, I cannot help with that request.", "root = Stack([])")) {
                view.setText(source);
                view.flush();
                assertTrue(view.correctionMessage().startsWith("Fix these errors:\n\n"), source);
                assertFalse(view.hasContent());
            }
            assertTrue(view.correctionMessage().contains("no visible content"), view::correctionMessage);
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
            // lang-core 1.3.0 reports parse-failed for a finished response with text but no statement.
            for (String source : List.of("garbage", "root =")) {
                view.push(source);
                view.flush();
                assertEquals("", view.correctionMessage());
                view.finish();
                view.flush();
                assertEquals(List.of(com.openui.lang.OpenUIErrorCode.ParseFailed),
                        view.getErrors().stream().map(com.openui.lang.OpenUIError::getCode).toList());
                assertTrue(view.correctionMessage().startsWith("Fix these errors:\n\n[parser] Response could not be parsed"
                        + " as valid openui-lang\nHint: The entire response must be valid openui-lang code starting with root = "),
                        view::correctionMessage);
            }
            view.push("");
            view.flush();
            assertEquals("", view.correctionMessage());
            view.finish();
            view.flush();
            assertTrue(view.getErrors().isEmpty());
            assertTrue(view.correctionMessage().startsWith("Fix these errors:\n\n[parser] No entry statement."),
                    view::correctionMessage);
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
                    Hint: Each of these statements needs itself to resolve, so the reference that closes the cycle resolves to nothing. Break the cycle.

                    [parser] Unresolved reference: missing""", view.correctionMessage());
            view.setText("root = Card([greeting])\ngreeting = TextContent(\"Hel");
            view.flush();
            assertEquals("Fix these errors:\n\n[parser] Incomplete output.", view.correctionMessage());
            view.setText("root = Card([TextContent(\"Ready\")])");
            view.flush();
            assertEquals("", view.correctionMessage());
        });
    }
}
