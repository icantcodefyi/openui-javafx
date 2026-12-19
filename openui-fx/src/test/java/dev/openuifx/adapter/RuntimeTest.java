package dev.openuifx.adapter;

import com.openui.lang.OpenUIErrorCode;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.*;
import javafx.collections.ListChangeListener;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.*;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

class RuntimeTest {
    private FxHarness app;

    @BeforeEach void mount() throws Exception { app = fx(FxHarness::new); }
    @AfterEach void unmount() throws Exception { fx(app::close); }

    @Test void standardLibraryAndTheme() throws Exception {
        var library = StandardLibrary.load();
        assertEquals(82, library.getComponentNames().size());
        assertTrue(library.isBindable("Input", "value"));
        for (String name : library.getComponentNames()) assertTrue(StandardLibrary.prompt().contains(name + "("), name);
        fx(() -> {
            var surface = new OpenUIView(StandardLibrary.spec(), new ComponentRegistry());
            surface.setDark(true);
            surface.setText("root = Stack([TextContent(\"Hi\")])");
            surface.flush();
            assertTrue(surface.getTheme().dark());
            assertTrue(surface.getErrors().isEmpty(), surface.getErrors()::toString);
            assertNotNull(surface.lookup(".openui-placeholder"));
        });
    }

    @Test void reactiveQueryWaitsForFinishAndDiscardsStaleResults() throws Exception {
        var requests = new LinkedHashMap<String, CompletableFuture<Object>>();
        fx(() -> {
            app.view.setToolProvider((tool, args) -> {
                var future = new CompletableFuture<Object>();
                requests.put((String) args.get("term"), future);
                return future;
            });
            app.view.push("""
                    $q = "a"
                    root = Stack([search, response])
                    search = Input("filter", "Search", $q)
                    args = {term: $q}
                    answer = Query("find", args, {value: "waiting"})
                    response = Text(answer.value)
                    """);
            app.view.flush();
            assertTrue(requests.isEmpty());
            assertEquals("waiting", label("response"), "§6.1 query default while streaming");
            app.view.finish();
            app.view.flush();
            assertEquals("waiting", label("response"));
            assertEquals(List.of("answer"), app.view.getQueryStatus().get("__openui_loading"));
        });
        requests.get("a").complete(Map.of("value", "first"));
        app.settle();
        fx(() -> {
            app.type("search", "b");
            app.view.flush();
            assertEquals("first", label("response"));
            assertEquals(List.of("answer"), app.view.getQueryStatus().get("__openui_refetching"));
            app.type("search", "c");
            app.view.flush();
        });
        requests.get("c").complete(Map.of("value", "new"));
        app.settle();
        requests.get("b").complete(Map.of("value", "old"));
        app.settle();
        fx(() -> assertEquals("new", label("response")));
    }

    @Test void dependentQueryWaitsAndRefreshesAfterRun() throws Exception {
        fx(() -> {
            app.responses.put("parent", Map.of("id", 4));
            app.responses.put("child", Map.of("value", "ok"));
            app.load("""
                    root = Stack([response, refresh])
                    first = Query("parent", {}, {id: 0})
                    second = Query("child", {id: first.id}, {value: "pending"})
                    response = Text(second.value)
                    refresh = Button("Refresh", Action([@Run(first), @ToAssistant("started")]))
                    """);
            assertEquals(1, app.calls.size());
        });
        app.settle();
        app.settle();
        fx(() -> {
            assertEquals(Map.of("id", 4d), app.calls.get(1).get("args"));
            assertEquals("ok", label("response"));
            app.responses.put("parent", Map.of("id", 5));
            app.click("refresh");
            assertEquals("started", app.events.get(0).get("humanFriendlyMessage"));
        });
        app.settle();
        app.settle();
        fx(() -> assertEquals(Map.of("id", 5d), app.calls.get(3).get("args")));
    }

    @Test void pollingUsesSeconds() throws Exception {
        var calls = new CountDownLatch(2);
        fx(() -> {
            app.view.setToolProvider((tool, args) -> {
                calls.countDown();
                return CompletableFuture.completedFuture("ready");
            });
            app.load("root = Stack([Text(q)])\nq = Query(\"tick\", {}, \"waiting\", 0.05)");
        });
        assertTrue(calls.await(60, TimeUnit.SECONDS));
    }

    @Test void failedMutationRejectsDoubleClickAndStopsSequence() throws Exception {
        var response = new CompletableFuture<>();
        var count = new AtomicInteger();
        fx(() -> {
            app.view.setToolProvider((tool, args) -> {
                count.incrementAndGet();
                assertEquals(Map.of("n", 3d), args);
                return response;
            });
            app.load("""
                    $n = 1
                    root = Stack([save, status])
                    request = Mutation("save", {n: $n})
                    status = Text(request.status)
                    save = Button("Save", Action([@Set($n, 3), @Run(request), @ToAssistant("saved")]))
                    """);
            assertEquals("idle", label("status"));
            app.click("save");
            app.click("save");
            app.view.flush();
            assertEquals("loading", label("status"));
            assertEquals(1, count.get());
        });
        response.completeExceptionally(new IllegalArgumentException("denied"));
        app.settle();
        fx(() -> {
            assertEquals("error", label("status"));
            assertTrue(app.events.isEmpty());
            assertEquals(OpenUIErrorCode.ToolError, app.view.getErrors().get(0).getCode());
        });
    }

    @Test void formValidatesBeforeDispatchAndCollectsBoundFields() throws Exception {
        fx(() -> {
            app.load("""
                    $email = ""
                    root = Stack([Form("contact", [email, send])])
                    email = Input("email", "Email", $email, {required: true, email: true})
                    send = Button("Send", @ToAssistant("Send", {priority: 1}))
                    """);
            app.click("send");
            app.view.flush();
            assertTrue(app.events.isEmpty());
            assertEquals("This field is required", ((TextField) app.find("email")).getPromptText());
            app.type("email", "invalid");
            app.click("send");
            assertTrue(app.events.isEmpty());
            app.type("email", "me@example.org");
            app.click("send");
            app.view.flush();
            assertNull(((TextField) app.find("email")).getPromptText());
            assertEquals(Map.of("contact", Map.of("email", Map.of("value", "me@example.org",
                    "componentType", "input"))), app.events.get(0).get("formState"));
        });
    }

    /**
     * §5.4 and §6.3's form state timing: the form is validated right before its first submitting
     * step, after the {@code @Set} steps before it, so the event and the check see the same state.
     */
    @Test void formValidatesAfterTheStepsBeforeTheSubmission() throws Exception {
        fx(() -> {
            app.load("""
                    $email = ""
                    $note = ""
                    root = Stack([Form("contact", [email, fill, bad])])
                    email = Input("email", "Email", $email, {required: true, email: true})
                    fill = Button("Fill & Submit", Action([@Set($email, "ok@example.com"), @ToAssistant("Submitted")]))
                    bad = Button("Bad", Action([@Set($note, "tried"), @Set($email, "nope"), @ToAssistant("Bad"),
                      @Set($note, "sent")]))
                    """);
            app.click("bad");
            app.view.flush();
            assertTrue(app.events.isEmpty());
            assertEquals("tried", app.view.getState().get("$note"));
            assertEquals("nope", app.view.getState().get("$email"));
            assertNotNull(((TextField) app.find("email")).getPromptText());

            app.click("fill");
            app.view.flush();
            assertEquals(1, app.events.size(), app.events::toString);
            assertEquals("Submitted", app.events.get(0).get("humanFriendlyMessage"));
            assertEquals(Map.of("contact", Map.of("email", Map.of("value", "ok@example.com",
                    "componentType", "input"))), app.events.get(0).get("formState"));
            assertNull(((TextField) app.find("email")).getPromptText());
        });
    }

    @Test void freshMessageClearsEditsAndErrorsAreObservableOnlyOnChange() throws Exception {
        fx(() -> {
            var changes = new AtomicInteger();
            app.view.getErrors().addListener((ListChangeListener<? super com.openui.lang.OpenUIError>)
                    change -> changes.incrementAndGet());
            app.view.setUnknownComponentRenderer(OpenUIView::unknownComponentNotice);
            String invalid = "root = Stack([NoSuchType()])";
            app.load(invalid);
            assertNotNull(app.view.lookup(".openui-placeholder"));
            app.load(invalid);
            assertEquals(1, changes.get());
            app.view.push("$s = \"partial");
            app.view.flush();
            assertEquals(2, changes.get());
            assertEquals("partial", app.view.getState().get("$s"));
            app.view.push(" string\"\nroot = Stack([Text($s)])");
            app.view.finish();
            app.view.flush();
            assertEquals("partial string", app.view.getState().get("$s"));
            app.view.push("root = Stack([Text(\"fresh\")])");
            app.view.flush();
            assertTrue(app.view.getState().isEmpty());
            assertNull(app.view.lookup(".openui-placeholder"));
        });
    }

    @Test void deferredChildrenCanMountBetweenPulses() throws Exception {
        fx(() -> {
            app.registry.register("Card", new FxComponent() {
                public Node create(UINode ui, RenderContext ctx) {
                    var box = new VBox(new Button("Expand"));
                    update(box, ui, ctx);
                    return box;
                }
                public boolean update(Node node, UINode ui, RenderContext ctx) {
                    var children = ((VBox) node).getChildren();
                    var button = (Button) children.get(0);
                    var info = ui.props().children("children").get(0);
                    button.setOnAction(event -> children.add(ctx.render(info)));
                    if (children.size() > 1) assertSame(children.get(1), ctx.render(info));
                    return true;
                }
            });
            app.load("root = Stack([Card(\"More\", [details])])\ndetails = Text(\"Revealed\")");
            ((Button) app.view.lookup(".button")).fire();
            assertEquals("Revealed", label("details"));
            app.view.flush();
            assertEquals("Revealed", label("details"));
        });
    }

    @Test void cyclesAndTheirDependentsStayBlocked() throws Exception {
        fx(() -> {
            app.responses.put("tool", "data");
            app.load("""
                    root = Stack([Text(c)])
                    a = Query("tool", {from: b}, "a")
                    b = Query("tool", {from: a}, "b")
                    c = Query("tool", {from: a}, "c")
                    """);
            assertTrue(app.calls.isEmpty());
            assertTrue(app.view.getErrors().stream().anyMatch(e -> e.getCode() == OpenUIErrorCode.QueryCycle));
        });
    }

    @Test void standardControlsReachHostCallbacks() throws Exception {
        fx(() -> {
            var view = new OpenUIView(StandardLibrary.load(), app.registry);
            var messages = new ArrayList<Object>();
            view.addAssistantListener((message, context, state) -> {
                messages.add(message);
                messages.add(context);
                messages.add(state.get("$name"));
            });
            view.addUrlOpener(messages::add);
            view.setText("""
                    $name = ""
                    root = Stack([name, go])
                    name = Input("name", "Name", "text", null, $name)
                    go = Button("Send", Action([@ToAssistant("Hi", 0), @OpenUrl("https://example.org"),
                        @OpenUrl("file:///not-a-web-url")]))
                    """);
            view.flush();
            ((TextField) view.lookup("#name")).setText("Lin");
            view.flush();
            ((Button) view.lookup("#go")).fire();
            assertEquals(List.of("Hi", 0d, "Lin", "https://example.org"), messages);

            // Custom host URL policy allows additional schemes when explicitly permitted
            messages.clear();
            view.setUrlPolicy(u -> u.startsWith("https://") || u.startsWith("mailto:"));
            view.setText("""
                    root = Stack([go])
                    go = Button("Mail", Action([@OpenUrl("mailto:team@example.org"), @OpenUrl("javascript:alert(1)")]))
                    """);
            view.flush();
            ((Button) view.lookup("#go")).fire();
            assertEquals(List.of("mailto:team@example.org"), messages);
        });
    }

    @Test void resetInvalidatesInFlightActionContinuation() throws Exception {
        var pending = new CompletableFuture<>();
        fx(() -> {
            app.view.setToolProvider((tool, args) -> pending);
            app.load("""
                    root = Stack([save])
                    save = Button("Save", Action([@Run(request), @ToAssistant("done")]))
                    request = Mutation("save", {})
                    """);
            app.click("save");
            app.view.reset();
            app.view.flush();
        });
        pending.complete("done");
        app.settle();
        fx(() -> {
            assertTrue(app.events.isEmpty());
            assertTrue(app.view.getChildren().isEmpty());
            assertTrue(app.view.getState().isEmpty());
        });
    }

    private String label(String id) { return ((Label) app.find(id)).getText(); }
}
