package dev.openuifx.adapter;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.ActionRef;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.UINode;
import dev.openuifx.components.StandardComponents;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Whether an action may run is a property of the frame that produced it, not of object
 * identity. Components that skip an update or keep an earlier handler must still be blocked
 * once their action becomes unfinished.
 */
class ActionSafetyTest {
    private static final String URL = "https://example.com/safe";

    /** Reads the action in update and never asks whether the answer is streaming. */
    private static final class Plain implements FxComponent {
        public Node create(UINode node, RenderContext ctx) {
            var button = new Button();
            button.getStyleClass().add("custom-action");
            update(button, node, ctx);
            return button;
        }

        public boolean update(Node existing, UINode node, RenderContext ctx) {
            var button = (Button) existing;
            button.setText(node.props().string("label"));
            ActionRef action = node.props().action("action");
            button.setOnAction(e -> ctx.dispatch(action));
            return true;
        }
    }

    /** Captures the action once, in create, and ignores every later frame. */
    private static final class Sticky implements FxComponent {
        public Node create(UINode node, RenderContext ctx) {
            var button = new Button(node.props().string("label"));
            button.getStyleClass().add("custom-action");
            ActionRef action = node.props().action("action");
            button.setOnAction(e -> ctx.dispatch(action));
            return button;
        }

        public boolean update(Node existing, UINode node, RenderContext ctx) { return true; }
    }

    private record Recorder(List<String> urls, List<String> messages) {}

    private static OpenUIView view(FxComponent button) {
        ComponentRegistry registry = StandardComponents.createRegistry();
        if (button != null) registry.register("Button", button);
        var view = new OpenUIView(StandardLibrary.load(), registry);
        new Scene(view);
        return view;
    }

    private static Recorder record(OpenUIView view) {
        var recorder = new Recorder(new ArrayList<>(), new ArrayList<>());
        view.addUrlOpener(recorder.urls::add);
        view.addAssistantListener((message, context, form) -> recorder.messages.add(message));
        return recorder;
    }

    private static void click(OpenUIView view, String selector) {
        Node node = view.lookup(selector);
        assertNotNull(node, selector);
        if (node instanceof ButtonBase button) button.fire();
        else node.getOnMouseClicked().handle(null);
    }

    private static boolean skipped(OpenUIView view) {
        return view.getErrors().stream().anyMatch(e -> e.getMessage().contains("Action skipped"));
    }

    private static void assertBlocked(OpenUIView view, Recorder recorder, String source) {
        view.flush();
        assertEquals(List.of(), recorder.urls, source);
        assertEquals(List.of(), recorder.messages, source);
        assertTrue(skipped(view), () -> source + " " + view.getErrors());
    }

    // Repro A: an unfinished action streamed, then finish() without any further text.
    @Test void streamedUnfinishedActionStaysBlockedAfterFinish() throws Exception {
        fx(() -> {
            Map<String, String> cases = Map.of(
                    ".openui-list-item", "root = Stack([item])\nitem = ListItem(\"Open\", \"Sub\", null, \"Go\", @OpenUrl(\"https://example.com/trun",
                    ".openui-card-tile-clickable", "root = Stack([cards])\ncards = ContextCardBlock([ContextCardItem(\"id\", \"Go\", \"Info\")], \"grid\", false, @OpenUrl(\"https://example.com/trun",
                    ".openui-icon-btn", "root = Stack([b])\nb = IconButton(\"Open\", Icon(\"star\"), @OpenUrl(\"https://example.com/trun",
                    ".custom-action", "root = Stack([b])\nb = Button(\"Go\", @OpenUrl(\"https://example.com/trun");
            for (FxComponent custom : List.of(new Plain(), new Sticky())) {
                cases.forEach((selector, source) -> {
                    var view = view(selector.equals(".custom-action") ? custom : null);
                    var recorder = record(view);
                    view.push(source);
                    view.flush();
                    view.finish();
                    view.flush();
                    click(view, selector);
                    assertBlocked(view, recorder, custom.getClass().getSimpleName() + " " + source);
                });
            }
        });
    }

    // Repro B: a complete program replaced by its own unfinished prefix.
    @Test void completeActionReplacedByUnfinishedPrefixIsBlocked() throws Exception {
        fx(() -> {
            record Case(String selector, String complete, String truncated, FxComponent button) {}
            String open = "@OpenUrl(\"" + URL + "\")";
            String cut = "@OpenUrl(\"" + URL;
            var cases = List.of(
                    new Case(".button", "root = Stack([btn])\nbtn = Button(\"Visit\", " + open + ")",
                            "root = Stack([btn])\nbtn = Button(\"Visit\", " + cut, null),
                    new Case(".button", "root = Stack([btn])\nbtn = Button(\"Delete all\")",
                            "root = Stack([btn])\nbtn = Button(\"Delete all", null),
                    new Case(".openui-icon-btn", "root = Stack([b])\nb = IconButton(\"Open\", Icon(\"star\"), " + open + ")",
                            "root = Stack([b])\nb = IconButton(\"Open\", Icon(\"star\"), " + cut, null),
                    new Case(".openui-card-tile-clickable",
                            "root = Stack([c])\nc = SnippetCardBlock([SnippetCardItem(\"a\", IconText(Icon(\"star\"), null, null, \"Label\"))], \"grid\", false, " + open + ")",
                            "root = Stack([c])\nc = SnippetCardBlock([SnippetCardItem(\"a\", IconText(Icon(\"star\"), null, null, \"Label\"))], \"grid\", false, " + cut, null),
                    new Case(".openui-card-tile-clickable",
                            "root = Stack([c])\nc = ContextCardBlock([ContextCardItem(\"id\", \"Go\", \"Info\")], \"grid\", false, " + open + ")",
                            "root = Stack([c])\nc = ContextCardBlock([ContextCardItem(\"id\", \"Go\", \"Info\")], \"grid\", false, " + cut, null),
                    new Case(".openui-list-item",
                            "root = Stack([i])\ni = ListItem(\"Open\", \"Sub\", null, \"Go\", " + open + ")",
                            "root = Stack([i])\ni = ListItem(\"Open\", \"Sub\", null, \"Go\", " + cut, null),
                    new Case(".custom-action", "root = Stack([btn])\nbtn = Button(\"Visit\", " + open + ")",
                            "root = Stack([btn])\nbtn = Button(\"Visit\", " + cut, new Plain()),
                    new Case(".custom-action", "root = Stack([btn])\nbtn = Button(\"Visit\", " + open + ")",
                            "root = Stack([btn])\nbtn = Button(\"Visit\", " + cut, new Sticky()));
            for (var c : cases) {
                var view = view(c.button);
                var recorder = record(view);
                view.setText(c.complete);
                view.flush();
                click(view, c.selector);
                assertEquals(1, recorder.urls.size() + recorder.messages.size(), c.complete);
                recorder.urls.clear();
                recorder.messages.clear();
                view.setText(c.truncated);
                view.flush();
                click(view, c.selector);
                assertBlocked(view, recorder, c.truncated);
            }
        });
    }

    @Test void unfinishedActionCompletedLaterRunsAgain() throws Exception {
        fx(() -> {
            for (FxComponent button : List.of(new Plain(), new Sticky())) {
                var view = view(button);
                var recorder = record(view);
                view.setText("root = Stack([btn])\nbtn = Button(\"Visit\", @OpenUrl(\"" + URL);
                view.flush();
                click(view, ".custom-action");
                view.flush();
                assertEquals(List.of(), recorder.urls);
                view.setText("root = Stack([btn])\nbtn = Button(\"Visit\", @OpenUrl(\"" + URL + "\"))");
                view.flush();
                click(view, ".custom-action");
                // A handler kept from the unfinished frame stays blocked; a refreshed one runs.
                assertEquals(button instanceof Sticky ? List.of() : List.of(URL), recorder.urls,
                        button.getClass().getSimpleName());
            }
        });
    }

    @Test void retainedSafeActionStillRunsAfterUnrelatedEdits() throws Exception {
        fx(() -> {
            for (FxComponent button : List.of(new Plain(), new Sticky())) {
                var view = view(button);
                var recorder = record(view);
                view.setText("root = Stack([btn, note])\nbtn = Button(\"Set\", Action([@Set($n, \"x\"), @OpenUrl(\"" + URL + "\")]))\nnote = TextContent(\"one\")\n$n = \"\"");
                view.flush();
                var node = view.lookup(".custom-action");
                view.setText("root = Stack([btn, note])\nbtn = Button(\"Set\", Action([@Set($n, \"x\"), @OpenUrl(\"" + URL + "\")]))\nnote = TextContent(\"two\")\n$n = \"\"");
                view.flush();
                assertSame(node, view.lookup(".custom-action"));
                click(view, ".custom-action");
                view.flush();
                assertEquals(List.of(URL), recorder.urls, button.getClass().getSimpleName());
                assertEquals("x", view.getState().get("$n"));
                assertFalse(skipped(view), view.getErrors()::toString);
            }
        });
    }

    @Test void textThatHasNotBeenRenderedCannotRunActions() throws Exception {
        fx(() -> {
            // OpenUIView applies text only while flushing, right before it renders. A Session
            // driven directly can hold text that no frame has judged yet.
            ComponentRegistry registry = StandardComponents.createRegistry();
            registry.register("Button", new Plain());
            var events = new ArrayList<dev.openuifx.api.ActionEvent>();
            var session = new Session(StandardLibrary.load(), registry, () -> {}, events::add);
            session.set("root = Stack([btn])\nbtn = Button(\"Visit\", @OpenUrl(\"" + URL + "\"))");
            var root = session.render();
            session.set("root = Stack([btn])\nbtn = Button(\"Visit\", @OpenUrl(\"" + URL);
            ((Button) root.lookup(".custom-action")).fire();
            assertEquals(List.of(), events);
            session.render();
            assertTrue(session.errors().stream().anyMatch(e -> e.getMessage().contains("changed before it was shown")),
                    session.errors()::toString);
        });
    }

    // §1.5: trailing commas are ignored, and lang-core 1.3.0 builds the same steps with them.
    @Test void trailingCommasBeforeAClosingBracketAreComplete() throws Exception {
        fx(() -> {
            record Case(String source, List<String> messages, Object x) {}
            var cases = List.of(
                    new Case("root = Button(\"Save\", Action([@Set($x, 1), @ToAssistant(\"Hi\"),]))\n$x = 0", List.of("Hi"), 1L),
                    new Case("root = Button(\"Save\", Action([@ToAssistant(\"Hi\",)]))", List.of("Hi"), null),
                    new Case("root = Button(\"Save\", Action([@ToAssistant(\"Hi\", {a: 1,})]))", List.of("Hi"), null),
                    new Case("root = Button(\"Save\", @ToAssistant(\"Hi\",))", List.of("Hi"), null),
                    new Case("root = Button(\"Save\", @OpenUrl(\"" + URL + "\",))", List.of(), null));
            for (var c : cases) {
                var view = view(null);
                var recorder = record(view);
                view.setText(c.source);
                view.flush();
                click(view, ".button");
                view.flush();
                assertFalse(skipped(view), () -> c.source + " " + view.getErrors());
                assertEquals(c.messages, recorder.messages, c.source);
                assertEquals(c.messages.isEmpty() ? List.of(URL) : List.of(), recorder.urls, c.source);
                if (c.x != null) assertEquals(((Number) c.x).doubleValue(),
                        ((Number) view.getState().get("$x")).doubleValue(), c.source);
            }
        });
    }

    @Test void danglingOperatorsBeforeAClosingBracketStayBlocked() throws Exception {
        fx(() -> {
            for (String source : List.of(
                    "root = Button(\"Save\", Action([@ToAssistant(\"Hi\" +)]))",
                    "root = Button(\"Save\", Action([@ToAssistant(\"Hi\", {a:})]))")) {
                var view = view(null);
                var recorder = record(view);
                view.setText(source);
                view.flush();
                click(view, ".button");
                assertBlocked(view, recorder, source);
            }
        });
    }

    @Test void urlPolicyChangeRefreshesRenderedLinks() throws Exception {
        fx(() -> {
            var view = new OpenUIView(dev.openuifx.ChatLibrary.load(),
                    dev.openuifx.components.ChatComponents.createRegistry());
            new Scene(view);
            view.setText("root = Card([TextContent(\"See [1]\")], [{title: \"Doc\", sourceName: \"Web\", url: \"https://blocked.example/doc\"}])");
            view.flush();
            var link = (javafx.scene.control.Hyperlink) view.lookup(".openui-md-link");
            assertFalse(link.isDisabled());
            view.setUrlPolicy(url -> url.startsWith("https://allowed.example/"));
            view.flush();
            link = (javafx.scene.control.Hyperlink) view.lookup(".openui-md-link");
            assertTrue(link.isDisabled());
            var opened = new ArrayList<String>();
            view.addUrlOpener(opened::add);
            link.fire();
            assertEquals(List.of(), opened);
        });
    }
}
