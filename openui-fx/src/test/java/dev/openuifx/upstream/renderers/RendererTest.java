package dev.openuifx.upstream.renderers;

import com.openui.lang.OpenUIErrorCode;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.adapter.FxHarness;
import dev.openuifx.api.*;
import dev.openuifx.components.StandardComponents;
import javafx.collections.ListChangeListener;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;

/** Case IDs below link to docs/upstream-tests/renderers.md, including each expanded Vitest row. */
class RendererTest {
    private FxHarness app;
    private OpenUIView view;

    @BeforeEach void mount() throws Exception {
        app = fx(FxHarness::new);
        view = app.view;
    }

    @AfterEach void close() throws Exception { fx(app::close); }

    private void push(String delta) {
        view.push(delta);
        view.flush();
    }

    private void finish() {
        view.finish();
        view.flush();
    }

    private void state(Map<String, ?> values) {
        view.setState(values);
        view.flush();
    }

    private String label(String id) { return ((Label) app.find(id)).getText(); }
    private TextField input() { return (TextField) view.lookup(".text-field"); }

    private static final String PROGRAM = """
            root = Stack([field, greeting])
            field = Input("name", null, $name)
            greeting = Text(@Upper($name))
            $name = "Ada"
            """;

    // Upstream: R001, R002, R045, R097, R099, R160, R250, R251, R252, R262, R291, R367, R384, R388, R389
    @Test void declarationCompletesAndEditsSurviveReplacement() throws Exception {
        fx(() -> {
            var defaults = new ArrayList<Map<String,Object>>();
            view.addStateListener(defaults::add);
            push(PROGRAM.substring(0, PROGRAM.indexOf("Ada") + 2));
            assertEquals("Ad", view.getState().get("$name"));
            push("a\"\n");
            finish();
            assertTrue(defaults.isEmpty());
            assertEquals("ADA", label("greeting"));
            var events = new ArrayList<Map<String, Object>>();
            view.addStateListener(events::add);
            app.type("field", "Bob");
            view.flush();
            app.load(PROGRAM.replace("Ada", "Eve"));
            assertEquals("BOB", label("greeting"));
            assertEquals(List.of(Map.of("$name", "Bob")), events);
        });
    }

    // Upstream: R142
    @Test void echoedSnapshotsCannotFreezePartialDefaults() throws Exception {
        fx(() -> {
            view.addStateListener(view::setState);
            push("root = Stack([heading])\nheading = Text($title)\n");
            push("$title = \"Quarterly rev");
            view.flush();
            push("enue\"\n");
            assertEquals("Quarterly revenue", label("heading"), view.getState().toString());
        });
    }

    // Upstream: R003, R111, R260, R390
    @Test void hydratedBindingAndFormRemainSeparate() throws Exception {
        fx(() -> {
            var contact = Map.of("email", Map.of("value", "saved"));
            view.setState(Map.of("$name", "Zed", "contact", contact));
            push(PROGRAM + "other = 1\n");
            assertEquals("ZED", label("greeting"));
            push("more = 2\n");
            finish();
            app.load("root = Stack([Form(\"contact\", [email])])\nemail = Input(\"email\")");
            assertEquals("saved", input().getText());
            assertEquals(contact, view.getState().get("contact"));
            assertEquals("Zed", view.getState().get("$name"));
        });
    }

    // Upstream: R056, R057, R058, R077, R103, R104, R106, R281, R294, R296, R360, R368, R370, R373
    @ParameterizedTest
    @ValueSource(strings = {"field", "Stack([field])", "Stack([Input(\"name\", null, $name)])"})
    void typingRetainsFocusAndEchoDoesNotLoop(String root) throws Exception {
        fx(() -> {
            push("$name = \"\"\nfield = Input(\"name\", null, $name)\nroot = " + root + "\n");
            var field = input();
            field.requestFocus();
            var events = new ArrayList<Map<String, Object>>();
            view.addStateListener(s -> { events.add(s); view.setState(s); });
            for (String text : List.of("a", "ab", "abc")) {
                field.appendText(text.substring(text.length() - 1));
                view.flush();
                view.flush();
                assertSame(field, input());
                assertSame(field, app.stage.getScene().getFocusOwner());
                assertEquals(text, field.getText());
                assertEquals(text.length(), events.size());
                assertEquals(Map.of("$name", text), events.get(text.length() - 1));
            }
            finish();
            assertEquals("abc", input().getText());
            state(Map.of("$name", "direct"));
            assertEquals("direct", field.getText());
            assertEquals(3, events.size());
        });
    }

    // Upstream: R024, R035, R050, R051, R052, R097, R100, R106, R107, R112, R121, R292, R293, R295, R369, R385
    @ParameterizedTest
    @ValueSource(strings = {"Input(\"email\")", "Form(\"profile\", [field])", "Stack([Form(\"profile\", [field])])"})
    void staticFieldTracksStoreWithoutFeedback(String root) throws Exception {
        fx(() -> {
            boolean page = root.startsWith("Input");
            var email = Map.of("email", Map.of("value", "before"));
            view.setState(page ? email : Map.of("profile", email));
            app.load("root = " + root + "\nfield = Input(\"email\")");
            var field = input();
            assertEquals("before", field.getText());
            field.requestFocus();
            var events = new ArrayList<Map<String, Object>>();
            view.addStateListener(events::add);
            field.setText("after");
            view.flush();
            var stored = Map.of("email", Map.of("value", "after"));
            assertEquals(List.of(page ? stored : Map.of("profile", stored)), events);
            state(page ? email : Map.of("profile", email));
            assertEquals("before", field.getText());
            assertSame(field, input());
            assertSame(field, app.stage.getScene().getFocusOwner());
            assertEquals(1, events.size());
        });
    }

    // Upstream: R025, R035, R098, R102, R113, R218, R246, R247, R248, R257, R258, R259, R312
    @Test void streamedNamesRouteEditsToCurrentScope() throws Exception {
        fx(() -> {
            push("root = Stack([Form(formName, [field, send])])\nfield = Input(fieldName)\nsend = Button(\"Submit\")\nfieldName = \"e\"\nformName = \"pro");
            var field = input();
            push("file\"\nfieldName = \"email\"\n");
            assertSame(field, input());
            field.setText("Ada");
            finish();
            app.click("send");
            var event = app.events.get(0);
            assertEquals("continue_conversation", event.get("type"));
            assertEquals("Submit", event.get("humanFriendlyMessage"));
            assertEquals("profile", event.get("formName"));
            assertEquals(Map.of("profile", Map.of("email", Map.of("value", "Ada", "componentType", "input"))),
                    event.get("formState"));
            assertEquals(Map.of("profile", Map.of("email", Map.of("value", "Ada"))), view.getState());
        });
    }

    // Upstream: R096, R116, R117, R118, R298, R352, R394, R398
    @Test void validationClearsOnlyEditedError() throws Exception {
        fx(() -> {
            app.load("""
                    root = Stack([Form("f", [a,b,send])])
                    a = Input("a", null, null, {required:true})
                    b = Input("b", null, null, {required:true})
                    send = Button("Send")
                    """);
            app.click("send");
            view.flush();
            assertTrue(app.events.isEmpty());
            for (String id : List.of("a","b"))
                assertEquals("This field is required", ((TextField) app.find(id)).getPromptText());
            app.type("a","one");
            view.flush();
            assertNull(((TextField) app.find("a")).getPromptText());
            assertEquals("This field is required", ((TextField) app.find("b")).getPromptText());
            app.type("b","two");
            app.click("send");
            assertEquals(Map.of("f", Map.of("a", Map.of("value","one"), "b", Map.of("value","two"))), view.getState());
            assertEquals(Map.of("f", Map.of("a", Map.of("value","one","componentType","input"),
                    "b", Map.of("value","two","componentType","input"))), app.events.get(0).get("formState"));
        });
    }

    private static final String CHIPS = "root = Chips(\"prefs\",\"multiple\",[ChipItem(\"java\",\"Java\")],null,[\"java\"])";

    // Upstream: R036, R046, R274, R276, R364, R366
    @Test void lastComponentDefaultCommitsBeforeFinishObserver() throws Exception {
        fx(() -> {
            var surface = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            var seen = new ArrayList<Map<String, Object>>();
            var edits = new ArrayList<Map<String, Object>>();
            surface.addStateListener(edits::add);
            surface.streamingProperty().addListener((o, old, streaming) -> {
                if (!streaming) seen.add(surface.getState());
            });
            surface.push(CHIPS.substring(0, CHIPS.length() - 5));
            surface.flush();
            assertTrue(surface.getState().isEmpty());
            surface.push(CHIPS.substring(CHIPS.length() - 5));
            surface.flush();
            assertTrue(surface.getState().isEmpty());
            surface.finish();
            surface.flush();
            assertEquals(List.of(Map.of("prefs", Map.of("value", List.of("java")))), seen);
            assertTrue(edits.isEmpty());
            var edited = Map.of("value", List.of("other"));
            surface.setState(Map.of("prefs", edited));
            surface.flush();
            surface.setText(CHIPS + "\n");
            surface.flush();
            assertEquals(edited, surface.getState().get("prefs"));
        });
    }

    // Upstream: R038, R039, R275, R365
    @Test void abandonedDefaultsNeverCommit() throws Exception {
        fx(() -> {
            for (boolean reset : List.of(true, false)) {
                var surface = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
                surface.push(CHIPS + "\n");
                surface.flush();
                if (reset) surface.reset();
                surface.push("root = TextContent(\"new\")\n");
                surface.finish();
                surface.flush();
                assertTrue(surface.getState().isEmpty());
                surface.setText(CHIPS);
                surface.flush();
                assertEquals(List.of("java"), ((Map<?,?>) surface.getState().get("prefs")).get("value"));
            }
        });
    }

    // Upstream: R139, R140, R141
    @Test void actionPayloadsAreCapturedAtEachStep() throws Exception {
        fx(() -> {
            app.load("""
                    root = Stack([a,b])
                    $x = 1
                    a = Button("a", @ToAssistant("A", {ticket:"T-42"}))
                    b = Button("b", Action([@OpenUrl("https://x.test"), @Set($x,2), @ToAssistant("B",0)]))
                    """);
            app.click("a");
            app.click("b");
            assertEquals(List.of("continue_conversation", "open_url", "continue_conversation"),
                    app.events.stream().map(e -> e.get("type")).toList());
            assertEquals(List.of("A", "", "B"), app.events.stream().map(e -> e.get("humanFriendlyMessage")).toList());
            assertEquals(List.of(Map.of("context",Map.of("ticket","T-42")), Map.of("url","https://x.test"),
                    Map.of("context",0d)), app.events.stream().map(e -> e.get("params")).toList());
            assertEquals(List.of(Map.of("$x",1d), Map.of("$x",1d), Map.of("$x",2d)),
                    app.events.stream().map(e -> e.get("formState")).toList());
        });
    }

    // Upstream: R135, R136, R219
    @Test void onlyExecutableCustomActionsReachHost() throws Exception {
        fx(() -> {
            String forged = "{type:\"custom_action\",name:\"CopyToClipboard\",params:{text:3}}";
            String plan = "{steps:[" + forged + "]}";
            for (String action : List.of(forged, "[" + forged + "]", plan, "Action([" + forged + "])",
                    "ps[0]", "{type:\"CopyToClipboard\",params:{text:3}}")) {
                app.load("root = Button(\"Go\"," + action + ")\nps = [" + plan + "]");
                app.click("root");
                assertTrue(app.events.stream().noneMatch(e -> "CopyToClipboard".equals(e.get("type"))), action);
            }
            app.events.clear();
            app.load("""
                    root = Stack([a,b])
                    a = Button("a", @CopyToClipboard("a"))
                    b = Button("b", Action([@CopyToClipboard("b"), @OpenUrl("https://x.test")]))
                    """);
            app.click("a");
            app.click("b");
            assertEquals(List.of("CopyToClipboard","CopyToClipboard","open_url"),
                    app.events.stream().map(e -> e.get("type")).toList());
            assertEquals(Map.of("text","a"), app.events.get(0).get("params"));
            assertEquals(Map.of("text","b"), app.events.get(1).get("params"));
        });
    }

    // Upstream: R205, R208
    @ParameterizedTest
    @ValueSource(strings = {"Query","Mutation"})
    void forwardAliasesReachProvider(String kind) throws Exception {
        fx(() -> {
            app.responses.put("save", true);
            app.load("""
                    root = Button("Go", @Run(job))
                    job = %s(tool,args)
                    tool = "save"
                    args = {amount:amount,nested:[alias]}
                    amount = 42
                    alias = amount
                    """.formatted(kind));
            if (kind.equals("Mutation")) {
                assertTrue(app.calls.isEmpty());
                app.click("root");
            }
            assertEquals(List.of(Map.of("tool","save","args",Map.of("amount",42d,"nested",List.of(42d)))), app.calls);
            assertTrue(view.getErrors().isEmpty(), view.getErrors()::toString);
        });
    }

    // Upstream: R206, R209
    @ParameterizedTest
    @ValueSource(strings = {"Query","Mutation"})
    void toolArgumentsUseCurrentState(String kind) throws Exception {
        fx(() -> {
            app.responses.put("save", true);
            String action = kind.equals("Query") ? "@Set($n,3)" : "Action([@Set($n,3),@Run(job)])";
            app.load("""
                    root = Button("Go", %s)
                    $n = 2
                    job = %s("save",args)
                    args = {amount:amount}
                    amount = $n * 10
                    """.formatted(action,kind));
            if (kind.equals("Query")) assertEquals(Map.of("amount",20d),app.calls.get(0).get("args"));
            app.click("root");
            view.flush();
            assertEquals(Map.of("amount",30d),app.calls.get(app.calls.size()-1).get("args"));
        });
    }

    // Upstream: R207, R210
    @ParameterizedTest
    @ValueSource(strings = {"Query","Mutation"})
    void missingFunctionRecoversAfterCorrection(String kind) throws Exception {
        String prefix = "root = Button(\"Go\", @Run(job))\njob = " + kind + "(\"save\",{amount:amount})\n";
        fx(() -> {
            app.responses.put("save",true);
            push(prefix);
            push("amount = @Missing(42)");
            assertTrue(view.getErrors().isEmpty());
            assertTrue(app.calls.isEmpty());
            finish();
            assertEquals(List.of("amount"), view.getErrors().stream()
                    .filter(e -> e.getCode() == OpenUIErrorCode.UnknownFunction).map(e -> e.getStatementId()).toList());
            if (kind.equals("Mutation")) app.click("root");
            assertEquals(Collections.singletonMap("amount",null),app.calls.get(0).get("args"));
        });
        app.settle();
        fx(() -> {
            app.load(prefix + "amount = @Sum([40,2])");
            assertTrue(view.getErrors().isEmpty(), view.getErrors()::toString);
            if (kind.equals("Mutation")) app.click("root");
            assertEquals(Map.of("amount",42d),app.calls.get(1).get("args"));
        });
    }

    private static final String QUERY = """
            root = Stack([result, retry])
            data = Query("slow", {}, "waiting")
            result = Text(data)
            retry = Button("Retry", @Run(data))
            """;

    // Upstream: R047, R048, R054, R055, R245, R299, R300
    @ParameterizedTest
    @ValueSource(booleans = {true,false})
    void loadingAndRefetchSettleOnBothOutcomes(boolean fail) throws Exception {
        var pending = new ArrayList<CompletableFuture<Object>>();
        var button = fx(() -> {
            view.setToolProvider((tool,args) -> {
                var next = new CompletableFuture<>();
                pending.add(next);
                return next;
            });
            app.load(QUERY);
            assertEquals("waiting", label("result"));
            return app.find("retry");
        });
        for (int i = 0; i < 2; i++) {
            int attempt = i;
            fx(() -> {
                if (attempt > 0) {
                    app.click("retry");
                    view.flush();
                }
                assertEquals(List.of("data"), view.getQueryStatus().get("__openui_loading"));
                assertEquals(attempt + 1,pending.size());
            });
            if (fail) pending.get(i).completeExceptionally(new IllegalStateException("Database offline"));
            else pending.get(i).complete("done" + i);
            app.settle();
            fx(() -> {
                assertSame(button,app.find("retry"));
                assertEquals(List.of(),view.getQueryStatus().get("__openui_loading"));
                if (fail) {
                    assertEquals(OpenUIErrorCode.ToolError,view.getErrors().get(0).getCode());
                    assertTrue(view.getErrors().get(0).getMessage().contains("Database offline"));
                } else assertEquals("done" + attempt,label("result"));
            });
        }
    }

    // Upstream: R078, R277, R278, R282, R304, R361
    @Test void providerCanBeRemovedReplacedAndResetInFlight() throws Exception {
        var late = new CompletableFuture<>();
        fx(() -> {
            app.responses.put("slow","first");
            app.load(QUERY);
        });
        app.settle();
        fx(() -> {
            assertEquals("first",label("result"));
            view.setToolProvider(null);
            view.flush();
        });
        app.settle();
        fx(() -> {
            assertEquals("waiting",label("result"));
            view.setToolProvider((t,a) -> CompletableFuture.completedFuture("second"));
            view.flush();
        });
        app.settle();
        fx(() -> {
            assertEquals("second",label("result"));
            assertTrue(view.getErrors().isEmpty());
            view.setToolProvider((t,a) -> late);
            view.flush();
            view.reset();
            view.flush();
        });
        late.completeExceptionally(new IllegalStateException("late"));
        app.settle();
        fx(() -> {
            assertTrue(view.getErrors().isEmpty());
            assertFalse(view.getQueryStatus().containsKey("data"));
            assertTrue(view.getChildren().isEmpty());
        });
    }

    // Upstream: R049, R302
    @Test void mutationSuccessRefetchesQuery() throws Exception {
        var save = new CompletableFuture<>();
        fx(() -> {
            view.setToolProvider((tool,args) -> {
                if (tool.equals("slow")) return CompletableFuture.completedFuture(save.isDone() ? "updated" : "original");
                assertEquals(Map.of("title","Created Ticket"),args);
                return save;
            });
            app.load(QUERY.replace("[result, retry]", "[result, retry, status, create]") + """
                    job = Mutation("save", {title:"Created Ticket"})
                    status = Text(job.status)
                    create = Button("Create", Action([@Run(job), @Run(data)]))
                    """);
        });
        app.settle();
        fx(() -> {
            assertEquals("original",label("result"));
            assertEquals("idle",label("status"));
            app.click("create");
            view.flush();
            assertEquals("loading",label("status"));
        });
        save.complete(true);
        app.settle();
        app.settle();
        fx(() -> {
            assertEquals("success",label("status"));
            assertEquals("updated",label("result"));
        });
    }

    private static class Probe implements FxComponent {
        final RuntimeException failure = new IllegalArgumentException("broken label");
        final List<Boolean> streaming = new ArrayList<>();
        int creates;

        public Node create(UINode ui, RenderContext context) {
            creates++;
            var label = new Label();
            update(label,ui,context);
            return label;
        }

        public boolean update(Node existing, UINode ui, RenderContext context) {
            streaming.add(context.isStreaming());
            String text = ui.props().string("text");
            if ("bad".equals(text)) throw failure;
            existing.setUserData(ui);
            ((Label) existing).setText(ui.type() + "/" + text);
            return true;
        }
    }

    // Upstream: R019, R020, R021, R022, R040, R073, R248, R253, R254, R255, R256, R339, R340, R341, R342, R353, R371, R372, R378
    @Test void registryOverridesReachNestedChildrenWithoutChangingBase() throws Exception {
        fx(() -> {
            var base = app.registry.all();
            var probe = new Probe();
            app.registry.register("Tag",probe).register("Text",probe);
            assertFalse(base.containsKey("Tag"));
            assertNotSame(probe,base.get("Text"));
            assertSame(probe,app.registry.get("Tag").orElseThrow());
            app.load("root = Tag(\"new\")");
            assertEquals("Tag/new", ((Label)view.getChildren().get(0)).getText());
            app.load("root = Stack([Card(\"title\", [Text(\"a\"), Tag(\"b\"), Text(\"c\")])])");
            var children = ((VBox)((VBox)view.getChildren().get(0)).getChildren().get(0)).getChildren();
            assertEquals(List.of("Text/a","Tag/b","Text/c"), children.stream().map(n -> ((Label)n).getText()).toList());
            assertEquals("a", ((UINode)children.get(0).getUserData()).props().string("text"));
            assertTrue(view.getErrors().isEmpty(), view.getErrors()::toString);
        });
    }

    // Upstream: R053, R060, R071, R211, R212, R213, R214, R215, R216, R217, R244, R279, R305, R306, R307, R308, R309, R310, R311, R397
    @Test void rootLifecycleAndStreamingContext() throws Exception {
        fx(() -> {
            assertFalse(view.isStreaming());
            app.load("");
            assertTrue(view.getChildren().isEmpty());
            var probe = new Probe();
            app.registry.register("Text",probe);
            var contents = new ArrayList<Boolean>();
            view.contentProperty().addListener((o, old, current) -> contents.add(current));
            for (int i = 0; i < 2; i++) {
                push("root = Text(\"he");
                assertTrue(view.isStreaming());
                var root = (Label)view.getChildren().get(0);
                assertEquals("Text",((UINode)root.getUserData()).type());
                assertEquals("Text/he",root.getText());
                push("llo\")");
                finish();
                assertSame(root,view.getChildren().get(0));
                assertEquals("Text/hello",root.getText());
                assertFalse(view.isStreaming());
                view.reset();
                view.flush();
                assertTrue(view.getChildren().isEmpty());
                assertTrue(view.getErrors().isEmpty());
            }
            assertEquals(List.of(true,true,false,true,true,false),probe.streaming);
            assertEquals(List.of(true,false,true,false),contents);
        });
    }

    // Upstream: R119
    @Test void entryDiagnosticsAndTernaryRoot() throws Exception {
        fx(() -> {
            app.load("title = Text(\"Orders\")");
            assertTrue(view.getChildren().isEmpty());
            assertEquals(List.of(OpenUIErrorCode.NoRoot),view.getErrors().stream().map(e -> e.getCode()).toList());
            app.load("$wide = false\nroot = $wide ? a : b\na = Stack([])\nb = Text(\"narrow\")");
            assertEquals("narrow", ((Label)view.getChildren().get(0)).getText());
            assertTrue(view.getErrors().isEmpty(),view.getErrors()::toString);
        });
    }

    // Upstream: R074, R240, R314
    @Test void listenersObserveMountedContentAndCurrentDiagnostics() throws Exception {
        fx(() -> {
            var seen = new ArrayList<String>();
            view.contentProperty().addListener((o, old, value) -> { if (value) seen.add("content " + label("x")); });
            app.load("root = Stack([x])\nx = Text(\"a\")");
            view.getErrors().addListener((ListChangeListener<com.openui.lang.OpenUIError>)
                    change -> seen.add(view.getErrors().size() + " " + label("x")));
            app.load("root = Stack([x,Nope()])\nx = Text(\"b\")");
            assertEquals(OpenUIErrorCode.UnknownComponent,view.getErrors().get(0).getCode());
            app.load("root = Stack([x])\nx = Text(\"c\")");
            assertEquals(List.of("content a","1 b","0 c"),seen);
        });
    }

    // Upstream: R061, R062, R087
    @Test void referencesRetainEditsThroughInsertionsAndMoves() throws Exception {
        fx(() -> {
            push("root = Stack([note,field,tail])\nfield = Input(\"f\")\ntail = Text(\"tail\")\n");
            var field = input();
            field.setText("typed");
            push("note = Text(\"first\")\n");
            assertSame(field,((VBox)app.find("root")).getChildren().get(1));
            finish();
            app.load(view.getText().replace("[note,field,tail]","[tail,note,field]"));
            assertSame(field,((VBox)app.find("root")).getChildren().get(2));
            assertEquals("typed",field.getText());
        });
    }

    // Upstream: R063, R064, R065
    @Test void duplicatesAreDistinctAndTypeOrDefinitionChangesRemount() throws Exception {
        fx(() -> {
            var probe = new Probe();
            app.registry.register("Text",probe).register("Tag",probe);
            String source = "root = Stack([a,a])\na = Text(\"x\")";
            app.load(source);
            var children = ((VBox)app.find("root")).getChildren();
            var first = children.get(0);
            var second = children.get(1);
            assertNotSame(first,second);
            app.load(source.replace("\"x\"","\"y\""));
            assertEquals(List.of(first,second),children);
            assertEquals("Text/y",((Label)second).getText());
            app.load(source.replace("Text","Tag"));
            assertNotSame(first,children.get(0));
            var tag = children.get(0);
            app.registry.register("Tag",new Probe());
            app.load(view.getText());
            assertNotSame(tag,children.get(0));
            app.load("root = Stack([])");
            assertTrue(children.isEmpty());
        });
    }

    // Upstream: R059, R079, R283, R362
    @Test void newMessageResetsTypedStateAndInstances() throws Exception {
        fx(() -> {
            app.load(PROGRAM);
            var field = input();
            field.setText("changed");
            view.flush();
            view.reset();
            app.load(PROGRAM);
            assertNotSame(field,input());
            assertEquals("Ada",input().getText());
            assertEquals("ADA",label("greeting"));
        });
    }

    // Upstream: R086, R115, R284, R376, R392
    @Test void unchangedSiblingAndStateReaderKeepTheirNativeNodes() throws Exception {
        fx(() -> {
            var visits = new ArrayList<String>();
            var probe = new Probe() {
                public boolean update(Node node, UINode ui, RenderContext ctx) {
                    visits.add(ui.props().string("text"));
                    ((Label) node).setText("Text/" + ui.props().string("text"));
                    return true;
                }
            };
            app.registry.register("Text",probe);
            push("$name = \"one\"\nroot = Stack([a,b,field])\na = Text($name)\nfield = Input(\"n\", null, $name)\nb = Text(\"t");
            var children = ((VBox)app.find("root")).getChildren();
            var a = (Label)children.get(0);
            var changes = new AtomicInteger();
            a.textProperty().addListener((o,old,value) -> changes.incrementAndGet());
            for (char c : "wo three four\")".toCharArray()) push(String.valueOf(c));
            finish();
            assertEquals("Text/two three four",((Label)children.get(1)).getText());
            assertEquals(0,changes.get());
            assertEquals(1, Collections.frequency(visits, "one"));
            visits.clear();
            input().setText("new");
            view.flush();
            assertEquals(1,changes.get());
            assertEquals("Text/new",a.getText());
            assertEquals(List.of("new"), visits);
            assertSame(a,children.get(0));
            assertEquals(2,probe.creates);
        });
    }

    private void renderFailure() {
        assertEquals(List.of(OpenUIErrorCode.RenderError),view.getErrors().stream().map(e -> e.getCode()).toList());
        var error = view.getErrors().get(0);
        assertEquals("Text",error.getComponent());
        assertTrue(error.getMessage().contains("broken label"));
    }

    // Upstream: R006, R009, R010, R016, R316, R323, R329
    @Test void failedFirstMountKeepsSiblingPositionsAndRetriesAtFinish() throws Exception {
        fx(() -> {
            var probe = new Probe();
            app.registry.register("Text",probe);
            push("root = Stack([Text(\"x\"),Card(\"c\",[bad]),Text(\"y\")])\nbad = Text(\"bad\")\n");
            var siblings = ((VBox)app.find("root")).getChildren();
            var child = ((VBox)siblings.get(1)).getChildren();
            var y = siblings.get(2);
            assertSame(view.lookup(".openui-render-error"),child.get(0));
            push("other = 1\n");
            assertTrue(view.getErrors().isEmpty());
            int attempts = probe.creates;
            finish();
            assertEquals(attempts + 1,probe.creates);
            renderFailure();
            app.load(view.getText().replace("\"bad\"","\"ok\""));
            assertSame(y,siblings.get(2));
            assertEquals("Text/ok",((Label)child.get(0)).getText());
            assertTrue(view.getErrors().isEmpty());
        });
    }

    // Upstream: R004, R005, R011, R012, R013, R067, R070, R221, R224, R225, R228, R229, R315, R317, R318, R319, R320, R325, R328
    @Test void lastGoodNodeSurvivesRepeatedFailuresAndRecovers() throws Exception {
        fx(() -> {
            app.registry.register("Text",new Probe());
            String source = "root = Stack([item,field,peer])\nitem = Text(\"ok\")\nfield = Input(\"f\")\npeer = Text(\"a\")\n";
            push(source);
            var children = ((VBox)app.find("root")).getChildren();
            var good = (Label)children.get(0);
            push("item = Text(\"bad\")\n");
            assertTrue(view.getErrors().isEmpty());
            finish();
            renderFailure();
            app.load(view.getText().replace("Text(\"a\")","Text(\"b\")"));
            assertEquals("Text/b",((Label)children.get(2)).getText());
            renderFailure();
            input().setText("typed");
            view.flush();
            renderFailure();
            assertSame(good,children.get(0));
            assertEquals("Text/ok",good.getText());
            app.load(source.replace("ok","fixed"));
            assertTrue(view.getErrors().isEmpty());
            assertNotSame(good,children.get(0));
            assertEquals("Text/fixed",((Label)children.get(0)).getText());
        });
    }

    // Upstream: R232, R233, R234, R235
    @Test void removalReplacementAndValidEndClearFailure() throws Exception {
        fx(() -> {
            app.registry.register("Text",new Probe());
            String invalid = "root = Stack([Text(\"bad\")])\n";
            app.load(invalid);
            renderFailure();
            app.load("root = Stack([Button(\"new\")])");
            assertTrue(view.getErrors().isEmpty());
            assertEquals("new",((Button)view.lookup(".button")).getText());
            app.load(invalid);
            renderFailure();
            app.load("root = Stack([])");
            assertTrue(view.getErrors().isEmpty());
            app.load(invalid);
            renderFailure();
            push(invalid);
            push("root = Text(\"valid\")\n");
            finish();
            assertEquals("Text/valid",((Label)view.getChildren().get(0)).getText());
            assertTrue(view.getErrors().isEmpty());
        });
    }

    // Upstream: R007, R008, R236, R237, R321, R330, R331
    @ParameterizedTest
    @ValueSource(strings = {"waiting","bad","done"})
    void queryRegistrationPrecedesRenderAndResultsRetryFailures(String result) throws Exception {
        var response = new CompletableFuture<>();
        fx(() -> {
            app.registry.register("Text",new Probe() {
                public boolean update(Node node,UINode ui,RenderContext context) {
                    if (!view.getQueryStatus().containsKey("data")) throw failure;
                    return super.update(node,ui,context);
                }
            });
            view.setToolProvider((t,a) -> response);
            app.load(result.equals("done") ? QUERY.replace("waiting","bad") : QUERY);
            if (result.equals("done")) renderFailure();
            else assertTrue(view.getErrors().isEmpty());
        });
        response.complete(result);
        app.settle();
        fx(() -> {
            if (result.equals("bad")) renderFailure();
            else {
                assertTrue(view.getErrors().isEmpty());
                assertEquals("Text/" + result, ((Label)((VBox)app.find("root")).getChildren().get(0)).getText());
            }
        });
    }

    // Upstream: R048, R088, R089, R090, R091, R285, R301, R379, R380, R381, R382
    @Test void customQuerySlotCanCancelRetryAndRecover() throws Exception {
        var requests = new ArrayList<CompletableFuture<Object>>();
        var clicks = new ArrayList<String>();
        var content = fx(() -> new Label());
        var loader = fx(() -> new Label("Loading tickets..."));
        var retry = fx(() -> new Button("Retry"));
        fx(() -> {
            app.registry.register("Text",new FxComponent() {
                public Node create(UINode ui,RenderContext context) {
                    var box = new VBox(content,loader,retry);
                    update(box,ui,context);
                    return box;
                }

                public boolean update(Node node,UINode ui,RenderContext context) {
                    var status = view.getQueryStatus();
                    boolean loading = !((List<?>)status.get("__openui_loading")).isEmpty();
                    boolean failed = !((List<?>)status.get("__openui_errors")).isEmpty();
                    content.setText(ui.props().string("text"));
                    content.setVisible(!failed);
                    content.setOpacity(loading ? 0.7 : 1);
                    loader.setVisible(loading);
                    retry.setVisible(failed);
                    return true;
                }
            });
            view.setToolProvider((t,a) -> {
                clicks.add("request");
                var future = new CompletableFuture<>();
                requests.add(future);
                return future;
            });
            app.load(QUERY);
            retry.setOnAction(event -> app.click("retry"));
            retry.addEventFilter(javafx.event.ActionEvent.ACTION,event -> {
                clicks.add("first");
                if (clicks.size() == 2) event.consume();
            });
            retry.addEventFilter(javafx.event.ActionEvent.ACTION,event -> clicks.add("second"));
            assertTrue(loader.isVisible());
            assertSame(app.stage.getScene(),loader.getScene());
            assertEquals(0.7,content.getOpacity());
        });
        requests.get(0).completeExceptionally(new IllegalStateException("offline"));
        app.settle();
        fx(() -> {
            assertTrue(retry.isVisible());
            assertFalse(content.isVisible());
            assertSame(app.stage.getScene(),content.getScene());
            retry.fire();
            view.flush();
            assertEquals(1,requests.size());
            clicks.clear();
            retry.fire();
            view.flush();
            assertEquals(List.of("first","second","request"),clicks);
        });
        requests.get(1).complete("ready");
        app.settle();
        fx(() -> {
            assertTrue(content.isVisible());
            assertEquals("ready",content.getText());
            assertEquals(1,content.getOpacity());
            assertFalse(loader.isVisible());
            assertFalse(retry.isVisible());
            assertTrue(view.getErrors().isEmpty());
        });
    }

    // Upstream: R280, R375
    @Test void listenersAddedAfterMountReceiveCurrentEvents() throws Exception {
        fx(() -> {
            app.load("root = Stack([])");
            var states = new ArrayList<Map<String,Object>>();
            view.addStateListener(states::add);
            var errors = new ArrayList<OpenUIErrorCode>();
            view.getErrors().addListener((ListChangeListener<com.openui.lang.OpenUIError>) c ->
                    c.getList().forEach(e -> errors.add(e.getCode())));
            var actions = new ArrayList<ActionEvent>();
            view.addActionListener(actions::add);
            app.load("root = Stack([go,field,Nope()])\ngo = Button(\"Go\")\nfield = Input(\"q\")");
            app.click("go");
            app.type("field","x");
            view.flush();
            assertEquals(List.of(OpenUIErrorCode.UnknownComponent),errors);
            assertEquals("Go",actions.get(0).humanFriendlyMessage());
            assertEquals(1,app.events.size());
            assertEquals(List.of(Map.of("q",Map.of("value","x"))),states);
        });
    }

    // Upstream: R001, R252, R262, R389
    @Test void defaultsAndHydrationAreSilent() throws Exception {
        fx(() -> {
            var frames = new ArrayList<Map<String,Object>>();
            view.addStateListener(frames::add);
            app.load(PROGRAM);
            state(Map.of("$name","restored"));
            assertTrue(frames.isEmpty());
            assertEquals("restored",input().getText());
        });
    }

    // Upstream: R391
    @Test void restoredFieldsReapplyOnlyOnDeclarationChanges() throws Exception {
        fx(() -> {
            var saved = Map.of("free",Map.of("value","restored"));
            view.setState(saved);
            String source = "$mode = \"a\"\nroot = Input(\"free\")";
            app.load(source);
            assertEquals("restored",input().getText());
            input().setText("edited");
            app.load(source + "\n");
            assertEquals("edited",input().getText());
            app.load(source.replace("\"a\"","\"b\""));
            assertEquals("restored",input().getText());
            state(saved);
            assertEquals("restored",input().getText());
        });
    }

    // Upstream: R108, R109
    @Test void fieldWritesDuringAndAfterFormStream() throws Exception {
        fx(() -> {
            push("root = Form(\"f\",[field,send])\nfield = Input(\"n\")\n");
            var field = input();
            var states = new ArrayList<Map<String,Object>>();
            view.addStateListener(states::add);
            field.setText("a");
            view.flush();
            push("send = Button(\"Send\")");
            finish();
            assertSame(field,input());
            assertEquals("a",field.getText());
            field.appendText("b");
            view.flush();
            app.click("send");
            assertEquals(2,states.size());
            assertEquals(Map.of("f",Map.of("n",Map.of("value","ab"))),states.get(1));
            assertEquals(Map.of("f",Map.of("n",Map.of("value","ab","componentType","input"))),app.events.get(0).get("formState"));
        });
    }

    // Upstream: R263, R264, R265, R269, R343, R344, R345, R349
    @Test void registryAndCatalogExposeDefinitions() throws Exception {
        fx(() -> {
            var registry = StandardComponents.createRegistry();
            assertEquals("Stack",StandardLibrary.load().getRootName());
            assertTrue(StandardLibrary.spec().contains("\"$defs\""));
            for (String name : List.of("Stack","TextContent")) {
                assertSame(registry.get(name).orElseThrow(),registry.all().get(name));
                assertFalse(StandardLibrary.load().componentParams(name).isEmpty());
                assertTrue(StandardLibrary.prompt().contains(name+"("));
            }
        });
    }

    // Upstream: R226
    @Test void componentWriteSchedulesRetryAfterThrow() throws Exception {
        fx(() -> {
            app.registry.register("Text",new Probe() {
                public boolean update(Node node,UINode ui,RenderContext context) {
                    if ("bad".equals(ui.props().string("text"))) context.write(new Binding("$v"),"new");
                    return super.update(node,ui,context);
                }
            });
            app.load("$v = \"bad\"\nroot = Text($v)");
            renderFailure();
            view.flush();
            assertEquals("Text/new",((Label)view.getChildren().get(0)).getText());
            assertTrue(view.getErrors().isEmpty());
        });
    }

    // Upstream: R271, R272, R273
    @Test void formSurvivesEmptyMergeChunkAndExplicitRestore() throws Exception {
        fx(() -> {
            String program = "root = Form(\"f\",[Input(\"q\")])\n";
            push(program);
            input().setText("abc");
            state(Map.of());
            push("extra = 42\n");
            assertEquals("abc",input().getText());
            finish();
            assertEquals("abc",input().getText());
            var saved = view.getState();
            view.reset();
            view.flush();
            assertTrue(view.getChildren().isEmpty());
            view.setState(saved);
            app.load(program);
            assertEquals("abc",input().getText());
        });
    }

    // Upstream: R063, R374, R396
    @Test void scalarArrayAndAbsentValuesReachCustomRenderer() throws Exception {
        // Tag normally requires a string. Use an optional, unconstrained slot like Vue Show.
        String schema;
        try (var stream = getClass().getResourceAsStream("/conformance/library.json")) {
            schema = new String(Objects.requireNonNull(stream).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)
                    .replace("\"text\": { \"type\": \"string\" }", "\"text\": {}")
                    .replace("\"required\": [\"text\"]", "\"required\": []");
        }
        fx(() -> {
            app.registry.register("Tag",new Probe() {
                public boolean update(Node node,UINode ui,RenderContext context) {
                    Object value = ui.props().raw("text");
                    ((Label)node).setText(text(value,context));
                    return true;
                }

                private String text(Object value,RenderContext context) {
                    if (value instanceof UINode child) return ((Label)context.render(child)).getText();
                    if (value instanceof List<?> list) {
                        var result = new StringBuilder();
                        for (Object part : list) result.append(text(part,context));
                        return result.toString();
                    }
                    return Objects.toString(value,"");
                }
            });
            var surface = new OpenUIView(schema,app.registry);
            surface.setText("root = Stack([Tag(\"s\"),Tag([\"x\",Text(\"y\"),false]),Tag()])");
            surface.flush();
            assertEquals(List.of("s","xyfalse",""), ((VBox)surface.getChildren().get(0)).getChildren().stream()
                    .map(n -> ((Label)n).getText()).toList());
        });
    }

    // Upstream: R069, R227
    @Test void coalescedChangesUpdateOnceAndDroppedStreamFailureStaysSilent() throws Exception {
        fx(() -> {
            var probe = new Probe();
            app.registry.register("Text",probe);
            var reports = new ArrayList<Object>();
            view.getErrors().addListener((ListChangeListener<com.openui.lang.OpenUIError>) c -> reports.addAll(c.getList()));
            push("root = Text(\"bad\")\n");
            view.setState(Map.of("$x","a"));
            app.load("root = Text(\"y\" + $x)");
            assertEquals("Text/ya",((Label)view.getChildren().get(0)).getText());
            assertEquals(2,probe.streaming.size());
            assertTrue(reports.isEmpty());
        });
    }

    // Upstream: R222, R322
    @Test void failedUpdateRetainsOriginalRendererUntilReplacementSucceeds() throws Exception {
        fx(() -> {
            app.registry.register("Tag",new Probe());
            app.registry.register("Text",new Probe());
            app.load("root = Tag(\"old\")");
            var original = view.getChildren().get(0);
            app.load("root = Text(\"bad\")");
            renderFailure();
            assertSame(original,view.getChildren().get(0));
            assertEquals("Tag/old",((Label)original).getText());
            app.load("root = Text(\"new\")");
            assertNotSame(original,view.getChildren().get(0));
            assertTrue(view.getErrors().isEmpty());
        });
    }

    // Upstream: R324, R326
    @Test void applicationEventFailureDoesNotMaskSameRenderFailure() throws Exception {
        fx(() -> {
            var probe = new Probe();
            app.registry.register("Text",probe);
            app.load("root = Stack([go, Text(\"ok\")])\ngo = Button(\"Go\")");
            view.addActionListener(event -> { throw probe.failure; });
            assertSame(probe.failure,assertThrows(IllegalArgumentException.class,() -> app.click("go")));
            assertTrue(view.getErrors().isEmpty());
            app.load(view.getText().replace("ok","bad"));
            renderFailure();
        });
    }

    // Upstream: R114, R297, R393
    @Test void typingSkipsUnchangedRows() throws Exception {
        fx(() -> {
            var probe = new Probe();
            app.registry.register("Text",probe);
            var stacks = new AtomicInteger();
            var stack = app.registry.get("Stack").orElseThrow();
            app.registry.register("Stack", new FxComponent() {
                public Node create(UINode ui, RenderContext ctx) { return stack.create(ui, ctx); }
                public boolean update(Node node, UINode ui, RenderContext ctx) {
                    stacks.incrementAndGet();
                    return stack.update(node, ui, ctx);
                }
            });
            var rows = new StringJoiner(",");
            for (int i = 0; i < 200; i++) rows.add("Stack([Text(\"r" + i + "\")])");
            app.load("$q = \"\"\nroot = Stack([Input(\"q\",null,$q)," + rows + "])");
            assertEquals(200,probe.creates);
            probe.streaming.clear();
            input().setText("hello");
            view.flush();
            assertEquals(Map.of("$q","hello"),view.getState());
            assertEquals(0,probe.streaming.size());
            assertEquals(1, stacks.get());
            assertEquals(200,probe.creates);
        });
    }

    // Upstream: R066
    @Test void prependPerformsOneNativeInsertionAndLinearRendererVisits() throws Exception {
        fx(() -> {
            for (int count : List.of(100,1000)) {
                view.reset();
                var probe = new Probe();
                app.registry.register("Text",probe);
                var names = new StringJoiner(",");
                var declarations = new StringBuilder();
                for (int i = 0; i < count; i++) {
                    names.add("s" + i);
                    declarations.append("s").append(i).append(" = Text(\"").append(i).append("\")\n");
                }
                app.load("root = Stack([" + names + "])\n" + declarations);
                var children = ((VBox)app.find("root")).getChildren();
                var old = List.copyOf(children);
                assertEquals(count,old.size());
                var additions = new AtomicInteger();
                var removals = new AtomicInteger();
                children.addListener((ListChangeListener<Node>) c -> {
                    while (c.next()) {
                        additions.addAndGet(c.getAddedSize());
                        removals.addAndGet(c.getRemovedSize());
                    }
                });
                probe.streaming.clear();
                app.load("root = Stack([head," + names + "])\nhead = Text(\"new\")\n" + declarations);
                assertEquals("Text/new",((Label)children.get(0)).getText());
                assertEquals(old,children.subList(1,children.size()));
                assertEquals(1,additions.get());
                assertEquals(0,removals.get());
                assertEquals(1,probe.streaming.size());
            }
        });
    }

    // Upstream: R037, R080, R081, R083, R084, R085
    @Test void finishedDefaultTargetsLatestFormNameAndHonorsRestore() throws Exception {
        fx(() -> {
            for (boolean restore : List.of(false,true)) {
                var surface = new OpenUIView(StandardLibrary.load(),StandardComponents.createRegistry());
                surface.push("root = Form(scope,Buttons([]),[choice])\n" +
                        CHIPS.replace("root =","choice =") + "\nscope = \"con");
                surface.flush();
                assertTrue(surface.getState().isEmpty());
                surface.push("tact\"\n");
                if (restore) surface.setState(Map.of("contact",Map.of("prefs",Map.of("value",List.of("other")))));
                surface.finish();
                surface.flush();
                assertEquals(Set.of("contact"),surface.getState().keySet());
                var fields = (Map<?,?>)surface.getState().get("contact");
                var entry = (Map<?,?>)fields.get("prefs");
                assertEquals(List.of(restore ? "other" : "java"),entry.get("value"));
            }
        });
    }

    // Upstream: R267, R270, R347, R350
    @Test void optionalAndMissingCatalogRoots() throws Exception {
        fx(() -> {
            var spec = StandardLibrary.spec();
            var optional = dev.openuifx.adapter.Program.library(spec.replace("\"root\": \"Stack\",",""));
            assertNull(optional.getRootName());
            assertTrue(optional.getComponentNames().contains("Stack"));
            var error = assertThrows(IllegalArgumentException.class, () ->
                    dev.openuifx.adapter.Program.library(spec.replace("\"root\": \"Stack\"","\"root\": \"Missing\"")));
            assertEquals("Root component \"Missing\" was not found in components", error.getMessage());
        });
    }

    // Upstream: R142
    @Test void explicitRestoreAfterQueuedResetStillApplies() throws Exception {
        fx(() -> {
            view.addStateListener(snapshot -> {
                view.reset();
                view.setState(snapshot);
            });
            push(PROGRAM);
            input().setText("Grace");
            view.flush();
            view.flush();
            assertFalse(view.isStreaming());
            assertEquals(Map.of("$name","Grace"),view.getState());
        });
    }

    // Upstream: R351, R358, R359
    @Test void hostAttributesVisibilityAndEventsStayOnViewRoot() throws Exception {
        fx(() -> {
            var clicks = new AtomicInteger();
            view.setId("msg");
            view.getStyleClass().add("chat");
            view.setStyle("-fx-opacity: 0.9;");
            view.getProperties().put("x","1");
            view.addEventHandler(javafx.event.ActionEvent.ACTION,e -> clicks.incrementAndGet());
            app.load("root = Stack([go])\ngo = Button(\"Go\")");
            var button = app.find("go");
            view.setVisible(false);
            assertSame(view.getScene(),button.getScene());
            view.setVisible(true);
            app.click("go");
            assertEquals(1,clicks.get());
            assertEquals(Set.of(view),view.lookupAll("#msg"));
            assertTrue(view.getStyleClass().contains("chat"));
            assertEquals("-fx-opacity: 0.9;",view.getStyle());
            assertEquals("1",view.getProperties().get("x"));
        });
    }

    // Upstream: R093, R094, R095
    @Test void lazyErrorSlotAndRetainedLoaderFollowRepeatedRetries() throws Exception {
        var requests = new ArrayList<CompletableFuture<Object>>();
        var loaders = new AtomicInteger();
        var failures = new AtomicInteger();
        var box = fx(() -> {
            view.setToolProvider((t,a) -> {
                var future = new CompletableFuture<>();
                requests.add(future);
                return future;
            });
            app.registry.register("Text",new FxComponent() {
                public Node create(UINode ui,RenderContext context) {
                    var slot = new VBox(new Label("Loading"),new Label());
                    loaders.incrementAndGet();
                    update(slot,ui,context);
                    return slot;
                }

                public boolean update(Node node,UINode ui,RenderContext context) {
                    var children = ((VBox)node).getChildren();
                    var status = view.getQueryStatus();
                    boolean loading = !((List<?>)status.get("__openui_loading")).isEmpty();
                    boolean failed = !((List<?>)status.get("__openui_errors")).isEmpty();
                    children.get(0).setVisible(loading);
                    ((Label)children.get(1)).setText(ui.props().string("text"));
                    if (failed && children.size() == 2) {
                        failures.incrementAndGet();
                        var retry = new Button("Retry");
                        retry.setOnAction(e -> app.click("retry"));
                        children.add(new VBox(new Label("Failed"),retry));
                    }
                    if (children.size() == 3) children.get(2).setVisible(failed);
                    return true;
                }
            });
            app.load(QUERY);
            return (VBox)((VBox)app.find("root")).getChildren().get(0);
        });
        for (int i = 0; i < 4; i++) {
            int index = i;
            fx(() -> {
                if (index > 0) {
                    if (index == 2) ((Button)box.lookup(".button")).fire();
                    else app.click("retry");
                    view.flush();
                }
                assertTrue(box.getChildren().get(0).isVisible());
                assertEquals(index < 2 ? 0 : 1,failures.get());
            });
            if (i % 2 == 0) requests.get(i).complete("rows " + i);
            else requests.get(i).completeExceptionally(new IllegalStateException("down"));
            app.settle();
            fx(() -> {
                assertFalse(box.getChildren().get(0).isVisible());
                if (index % 2 == 0) assertEquals("rows " + index,((Label)box.getChildren().get(1)).getText());
                if (index > 0) assertEquals(index % 2 == 1,box.getChildren().get(2).isVisible());
                assertEquals(1,loaders.get());
            });
        }
        assertEquals(1,failures.get());
    }

    // Upstream: R115, R392
    @Test void readersTrackOnlyTheirBindingOrFormField() throws Exception {
        fx(() -> {
            var reads = new ArrayList<String>();
            app.registry.register("Text", new Probe() {
                public boolean update(Node node, UINode ui, RenderContext ctx) {
                    String key = ui.props().string("text");
                    reads.add(key);
                    var value = key.startsWith("$") ? ctx.read(new Binding(key)) : ctx.form().value(key);
                    ((Label)node).setText(String.valueOf(value));
                    return true;
                }
            });
            push("$q = \"\"\nroot = Stack([Input(\"x\"),Stack([Text(\"x\"),Text(\"x\"),Text(\"$q\")]),b])\nb = Button(\"t");
            assertEquals(List.of("x","x","$q"), reads);
            reads.clear();
            for (char c : "wo three\")".toCharArray()) push(String.valueOf(c));
            finish();
            assertTrue(reads.isEmpty());
            input().setText("typed");
            view.flush();
            assertEquals(List.of("x","x"), reads);
            var row = (VBox)((VBox)app.find("root")).getChildren().get(1);
            for (int i = 0; i < 2; i++) assertEquals("typed", ((Label)row.getChildren().get(i)).getText());
            reads.clear();
            state(Map.of("$q","Ann"));
            assertEquals(List.of("$q"), reads);
            assertEquals("Ann", ((Label)row.getChildren().get(2)).getText());
            reads.clear();
            view.setDark(true);
            view.flush();
            assertEquals(List.of("x","x","$q"), reads);
        });
    }

    // Upstream: R012, R070, R319, R320
    @Test void failedInstanceRemountsOnUnrelatedEdit() throws Exception {
        fx(() -> {
            var probe = new Probe() {
                public boolean update(Node node, UINode ui, RenderContext ctx) {
                    if (node.getUserData() != null) throw failure;
                    return super.update(node, ui, ctx);
                }
            };
            app.registry.register("Text", probe);
            String source = "root = Stack([Text(\"ok\"),Input(\"q\")])";
            app.load(source);
            var children = ((VBox)app.find("root")).getChildren();
            var original = children.get(0);
            view.setDark(true);
            view.flush();
            renderFailure();
            assertSame(original,children.get(0));
            input().setText("a");
            view.flush();
            assertTrue(view.getErrors().isEmpty());
            assertNotSame(original,children.get(0));
            assertEquals("Text/ok", ((Label)children.get(0)).getText());
            assertEquals(2,probe.creates);
        });
    }

    // Upstream: R161, R162, R163, R164, R165
    @Test void unframedProgramsPreserveSource() throws Exception {
        fx(() -> {
            for (String source : Arrays.asList(null, "", "  \n", "root = Text(\"Hello\")",
                    "```openui-lang\nroot = Text(\"Hello\")\n```\n")) {
                view.reset();
                if (source != null) view.setText(source);
                view.flush();
                assertEquals(Objects.requireNonNullElse(source,""), view.getText());
                view.reset();
                push(Objects.requireNonNullElse(source,""));
                assertEquals(Objects.requireNonNullElse(source,""), view.getText());
                finish();
                assertEquals(Objects.requireNonNullElse(source,""), view.getText());
            }
        });
    }

    // Upstream: R122
    @Test void storedMessageShowsContent() throws Exception {
        fx(() -> {
            app.load("]]>openui:content\nroot = Text(\"hi\")\n]]>openui:context\n[{}]\n]]>openui:end");
            assertEquals("hi", label("root"));
        });
    }

    // Upstream: R197, R198, R199, R200, R201, R202
    @Test void markersRemainLiteral() throws Exception {
        fx(() -> {
            var programs = Map.of(
                    "root = Text(\"]]>openui:scripts\")\n", "]]>openui:scripts",
                    "root = Text(']]>openui:end')\n", "]]>openui:end",
                    "root = Text(\"An escaped quote: \\\" and marker: ]]>openui:end\")\n", "An escaped quote: \" and marker: ]]>openui:end",
                    "root = Text(\"A trailing backslash: \\\\\")\n", "A trailing backslash: \\",
                    "// Ignore \"]]>openui:scripts\nroot = Text(\"Hello\")\n", "Hello",
                    "# Ignore ' ]]>openui:end\nroot = Text(\"Hello\")\n", "Hello");
            programs.forEach((source, expected) -> {
                app.load(source);
                assertEquals(source, view.getText());
                assertEquals(expected, label("root"));
                assertTrue(view.getErrors().isEmpty(), view.getErrors().toString());
                app.load("]]>openui:content\n" + source + "]]>openui:end");
                assertEquals(source.stripTrailing(),view.getText());
                assertEquals(expected, label("root"));
                assertTrue(view.getErrors().isEmpty(), view.getErrors().toString());
            });
        });
    }

    // Upstream: R167, R171, R193, R194, R195
    @Test void framedProgramShowsContentWithOrWithoutEnd() throws Exception {
        fx(() -> {
            String source = "]]>openui:content\n```openui-lang\nroot = Text(\"Hello\")\n```\n";
            String scripts = "]]>openui:scripts {\"count\":1}\n"
                    + "[{\"name\":\"sales_total\",\"code\":\"async ({ tools }) => tools.get_sales({})\"}]\n";
            for (String tail : List.of("]]>openui:end", "", scripts, "]]>openui:unknown",
                    "]]>openui:scripts {\"count\":0}\n[]\n]]>openui:end")) {
                view.reset();
                push(source + tail);
                assertTrue(view.isStreaming());
                finish();
                assertFalse(view.isStreaming());
                assertEquals("```openui-lang\nroot = Text(\"Hello\")\n```" + (tail.isEmpty() ? "\n" : ""), view.getText());
                assertEquals("Hello", label("root"));
                assertTrue(view.getErrors().isEmpty(), view.getErrors().toString());
            }
        });
    }

    // Upstream: R190, R191, R192
    @Test void unfinishedHeadersAreNotContent() throws Exception {
        fx(() -> {
            for (String header : List.of("]]", "]]>openui:content?name=Sales")) {
                view.reset();
                push(header);
                assertEquals("",view.getText());
                assertFalse(view.hasContent());
                assertTrue(view.getStreamingErrors().isEmpty(), view.getStreamingErrors().toString());
            }
            finish();
            assertFalse(view.hasContent());
            // A finished response with text but no program: lang-core 1.3.0's renderer reports parse-failed.
            assertEquals(List.of(com.openui.lang.OpenUIErrorCode.ParseFailed),
                    view.getErrors().stream().map(com.openui.lang.OpenUIError::getCode).toList());
        });
    }

    // Upstream: R168, R169, R189, R204
    @Test void framedProgramsUseLatestContentAcrossLineEndings() throws Exception {
        fx(() -> {
            String header = "]]>openui:content?name=Sales\n";
            String source = header + "```openui-lang\nroot = Text(\"Hello\")\n```\n"
                    + "]]>openui:scripts {\"count\":1}\n"
                    + "[{\"name\":\"sales_total\",\"code\":\"async ({ tools }) => tools.get_sales({})\"}]\n]]>openui:end";
            int start = source.indexOf("```");
            int end = source.indexOf("]]>openui:scripts");
            for (int i = 1; i <= source.length(); i++) {
                push(source.substring(i - 1, i));
                assertTrue(view.isStreaming());
                assertTrue(view.getErrors().isEmpty());
                assertEquals(source.substring(start, Math.max(start, Math.min(i, end))).stripTrailing(),
                        view.getText().stripTrailing(), "prefix " + i);
            }
            finish();
            assertTrue(view.getErrors().isEmpty());
            assertEquals("Hello", label("root"));
            app.load(header + "root = Text(\"Broken" + source);
            assertEquals("Hello", label("root"));
            assertEquals(source.substring(start,end).stripTrailing(),view.getText());
            app.load(source.replace("\n","\r\n") + "\r\n");
            assertEquals("Hello", label("root"));
            assertTrue(view.getErrors().isEmpty());
            app.load(source + "\n]]>openui:content\nroot = Text(\"Updated\")\n]]>openui:end");
            assertEquals("Updated", label("root"));
            assertEquals("root = Text(\"Updated\")", view.getText());
            assertTrue(view.getErrors().isEmpty());
        });
    }

    // Upstream: R392
    @Test void registeredFieldsSkipUnrelatedChanges() throws Exception {
        fx(() -> {
            var delegate = app.registry.get("Input").orElseThrow();
            var updates = new ArrayList<String>();
            app.registry.register("Input", new FxComponent() {
                public Node create(UINode ui, RenderContext ctx) { return delegate.create(ui, ctx); }
                public boolean update(Node node, UINode ui, RenderContext ctx) {
                    updates.add(ui.props().string("name"));
                    return delegate.update(node, ui, ctx);
                }
            });
            push("root = Stack([a,b,c])\na = Input(\"x\")\nb = Input(\"y\")\nc = Text(\"s");
            for (char c : "treaming text\")".toCharArray()) push(String.valueOf(c));
            finish();
            assertTrue(updates.isEmpty());
            app.type("a","typed");
            view.flush();
            assertEquals(List.of("x"), updates);
            assertEquals("typed", ((TextField)app.find("a")).getText());
        });
    }
}
