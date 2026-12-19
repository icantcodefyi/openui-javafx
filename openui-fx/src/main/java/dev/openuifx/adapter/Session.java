package dev.openuifx.adapter;

import com.openui.lang.*;
import dev.openuifx.api.*;
import javafx.scene.Node;
import kotlin.Unit;

import java.net.URI;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static dev.openuifx.adapter.Values.*;

/** FX-thread owner of one message, including its parser, state, node tree and asynchronous work. */
public final class Session {
    private final Library library;
    private final ComponentRegistry registry;
    private final Runnable invalidate;
    private final Consumer<ActionEvent> listener;
    private final Tools tools = new Tools(this);
    private final List<OpenUIError> errors = new ArrayList<>();
    // Diagnostics from action sequences. They outlive renders and end with the program.
    private final List<OpenUIError> actionErrors = new ArrayList<>();
    // Advanced only by a fresh message or a different program, never by a patch, so a
    // suspended action sequence survives edits to unrelated statements.
    private long epoch;
    private List<String> unresolved = List.of();
    private List<String> cyclic = List.of();
    private ParseResult parsed;
    // The result last rendered and what that render found unfinished. Actions are judged
    // against them, so text that has not been rendered yet cannot run anything.
    private ParseResult rendered;
    private Safety frame = Safety.NONE;
    private Definitions definitions;
    private boolean content;
    private Program program;
    private Reconciler reconciler;
    private Predicate<String> urlPolicy;
    private final PendingSlots pendingSlots = new PendingSlots(this);
    private final UnknownSlots unknownSlots;
    private Set<String> placedUnknown = Set.of();
    private FxComponent unknownComponent = unknownComponents(null);
    private boolean showsUnknown;
    private boolean holdPendingSlots;
    private boolean showUnsettled;
    private final Map<String, OpenUIValue> restoredForms = new LinkedHashMap<>();
    private OpenUIObject declarations;
    // setText replaced the program since the last frame. Restored forms apply again when its
    // declarations differ. A patch or a streamed chunk edits the same program and keeps edits.
    private boolean replaced;
    private boolean edited;
    private boolean rendering;
    // The root the last frame returned. A frame that fails as a whole keeps it on screen.
    private Node shown;
    StreamingEdits edits;
    Store store;
    Theme theme = Themes.LIGHT;

    public Session(Library library, ComponentRegistry registry, Runnable invalidate, Consumer<ActionEvent> listener) {
        this.library = Catalog.forRenderer(Objects.requireNonNull(library));
        unknownSlots = new UnknownSlots(this.library);
        this.registry = Objects.requireNonNull(registry);
        this.invalidate = invalidate;
        this.listener = listener;
        reset();
    }

    public void reset() {
        tools.clear();
        errors.clear();
        endPrograms();
        restoredForms.clear();
        declarations = null;
        edited = false;
        store = new Store();
        edits = new StreamingEdits();
        program = new Program(library);
        program.settled(!showUnsettled);
        reconciler = new Reconciler(this, registry);
        shown = null;
    }

    public void push(String delta) {
        // Before the first parse the fresh store may already contain restored values.
        if (!streaming() && result() != null) reset();
        program.push(delta);
        if (program.takeRetry()) retry();
    }

    /**
     * A retry section replaces the answer streamed so far. Drop what the abandoned program
     * declared or fetched, and what the user typed into it, as if the message had held only
     * the retry. Host-restored forms apply again on the next render.
     */
    private void retry() {
        tools.clear();
        endPrograms();
        store = new Store();
        edits.abandon();
        declarations = null;
    }

    public void finish() { program.finish(); }
    public void set(String text) {
        if (streaming() || !text.equals(program.text())) endPrograms();
        program.set(text);
        replaced = true;
    }
    public void patch(String patch) { program.patch(patch); }
    public String text() { return program.text(); }
    /** The text the current result was parsed from. While streaming it can stop short of {@link #text()}. */
    String shownText() { return program.shown(); }
    /** The component the shown text leaves open innermost, or "". */
    String openType() { return program.openType(); }
    public boolean streaming() { return program.streaming(); }

    /** Whether containers hold the places of children that wait on later statements. Off by default (§4 rule 5). */
    public void holdPendingSlots(boolean hold) { holdPendingSlots = hold; }
    public boolean holdsPendingSlots() { return holdPendingSlots; }

    /** Whether a stream shows every prefix as the parser closes it, instead of only what has settled. Off by default. */
    public void showUnsettled(boolean show) {
        showUnsettled = show;
        program.settled(!show);
    }
    public boolean showsUnsettled() { return showUnsettled; }

    List<dev.openuifx.api.PendingSlot> pendingSlots(dev.openuifx.api.UINode node, String slot) {
        return pendingSlots.find(node, slot);
    }
    public void theme(Theme value) { theme = value; }

    /**
     * What shows in the place of a call to a component the library does not define: the node
     * {@code renderer} makes for its name, or an invisible node when it returns null. A null
     * {@code renderer} places nothing, so the call is dropped as spec §8.4 says. A new renderer
     * rebuilds every notice on the next render.
     */
    public void unknownRenderer(java.util.function.Function<String, Node> renderer) {
        unknownComponent = unknownComponents(renderer);
        showsUnknown = renderer != null;
    }

    /** Names of unknown components the last render showed in the slot where they were written. */
    public Set<String> placedUnknown() { return placedUnknown; }

    FxComponent unknownComponent() { return unknownComponent; }

    /** Whether the library defines a component called {@code type}. */
    boolean defines(String type) { return library.getComponentNames().contains(type); }

    private static FxComponent unknownComponents(java.util.function.Function<String, Node> renderer) {
        return new FxComponent() {
            @Override public Node create(UINode node, RenderContext ctx) {
                Node notice = renderer == null ? null : renderer.apply(node.type());
                if (notice != null) return notice;
                var nothing = new javafx.scene.layout.Region();
                nothing.setManaged(false);
                nothing.setVisible(false);
                return nothing;
            }

            @Override public boolean update(Node existing, UINode node, RenderContext ctx) { return true; }
        };
    }
    public void urlPolicy(Predicate<String> policy) { this.urlPolicy = policy; }
    public void provider(ToolProvider value) { tools.provider(value); }
    public void polling(boolean value) { tools.polling(value); }
    public Map<String, Object> state() {
        if (rendering) reconciler.watchHostSnapshot();
        return Values.data(store.getSnapshot());
    }

    /**
     * Freeze input on submission, then update whichever store is current at execution.
     * {@code adjust} may rewrite or drop (null) each value against the store as it is then.
     */
    Runnable stateUpdate(Map<String, ?> values, java.util.function.BiFunction<String, OpenUIValue, OpenUIValue> adjust) {
        var edits = new LinkedHashMap<String, OpenUIValue>();
        values.forEach((key, value) -> edits.put(Objects.requireNonNull(key), of(value)));
        return () -> edits.forEach((key, frozen) -> {
            var value = adjust.apply(key, frozen);
            if (value == null) return;
            if (!key.startsWith("$")) restoredForms.put(key, value);
            store.set(key, value, false);
        });
    }

    public Map<String, Object> status() {
        if (rendering) reconciler.watchHostSnapshot();
        return tools.status();
    }
    public boolean missingEntry() { return result() != null && !result().getHasRoot(); }
    public List<OpenUIError> streamingErrors() { return streaming() ? List.copyOf(errors) : List.of(); }
    public List<OpenUIError> errors() { return streaming() ? List.of() : List.copyOf(errors); }
    /** Sorted names the program references without defining, as of the last render. */
    public List<String> unresolved() { return unresolved; }
    /** Sorted names that are defined but cannot resolve because they reach themselves, as of the last render. */
    public List<String> cyclic() { return cyclic; }
    /** Whether the last render produced at least one element that shows something. */
    public boolean hasContent() { return content; }
    /** Whether the parser reported the current program as incomplete. */
    public boolean incomplete() { return result() != null && result().getMeta().getIncomplete(); }

    private void endPrograms() {
        epoch++;
        actionErrors.clear();
    }

    Program program() { return program; }

    /** Most recent parser output, before evaluation. */
    public ParseResult result() { return program.result(); }

    /** The library this session parses with, as the renderer adapted it. */
    Library library() { return library; }

    void changed() { invalidate.run(); }

    EvaluationContext context() { return context(errors); }

    /**
     * For evaluation a user action starts outside a frame, such as a {@code @Set} value or a
     * mutation's arguments. Its errors outlive the next render, which rebuilds {@code errors},
     * and are reported with the other action diagnostics (§3.6, §8.2).
     */
    EvaluationContext actionContext() { return context(actionErrors); }

    private EvaluationContext context(List<OpenUIError> sink) {
        return new EvaluationContext(store.getSnapshot(), tools.data, tools.mutations,
                error -> {
                    if (!sink.contains(error)) sink.add(error);
                    return Unit.INSTANCE;
                }, null);
    }

    /**
     * Renders the current program. Generated content never makes this throw (§10): a failure
     * that escapes every narrower recovery is reported as a {@code runtime-error}, and the last
     * frame's tree stays on screen, as for a component renderer that throws (§8.2).
     */
    public Node render() {
        try {
            shown = frame();
        } catch (RuntimeException | StackOverflowError failure) {
            errors.add(internalError("Rendering failed", failure));
        }
        return shown;
    }

    /**
     * Runs a queued host command, such as {@code push} or {@code setText}, so that a failure in
     * it is reported as a {@code runtime-error} until the message ends instead of escaping the
     * frame. Later commands and the render still run.
     */
    public void apply(Runnable command) {
        try {
            command.run();
        } catch (RuntimeException | StackOverflowError failure) {
            actionErrors.add(internalError("Reading the program failed", failure));
        }
    }

    private static OpenUIError internalError(String what, Throwable failure) {
        String reason = failure.getMessage() == null ? failure.getClass().getSimpleName()
                : failure.getClass().getSimpleName() + ": " + failure.getMessage();
        return new OpenUIError(OpenUIErrorSource.Runtime, OpenUIErrorCode.RuntimeError,
                what + ": " + reason, null, null, null, null,
                "The view kept what it last showed. This is a renderer bug: report the program that caused it.", null);
    }

    /** Test hook: runs at the start of every frame, so tests can make one fail. */
    static volatile Runnable frameProbe;

    private Node frame() {
        errors.clear();
        if (frameProbe != null) frameProbe.run();
        var result = result();
        rendered = result;
        frame = Safety.NONE;
        if (result == null) {
            unresolved = List.of();
            cyclic = List.of();
            content = false;
            if (program.failure() != null) errors.add(parseException(program.failure()));
            placedUnknown = Set.of();
            return null;
        }
        // §8.2, as lang-core's renderer reports it: a finished response with text but no statement.
        if (!streaming() && program.responded() && result.getMeta().getStatementCount() == 0) {
            errors.add(new OpenUIError(OpenUIErrorSource.Parser, OpenUIErrorCode.ParseFailed,
                    "Response could not be parsed as valid openui-lang", null, null, null, null,
                    "The entire response must be valid openui-lang code starting with root = "
                            + Objects.requireNonNullElse(library.getRootName(), "Root") + "(...)", null));
        }
        errors.addAll(result.getMeta().getErrors());
        var defaults = result.getStateDeclarations();
        store.initialize(streaming() ? defaults : withoutAutoDeclared(defaults), EMPTY);
        if (!restoredForms.isEmpty() && (declarations == null || replaced && !defaults.equals(declarations))) {
            restoredForms.forEach((key, value) -> store.set(key, value, false));
        }
        declarations = defaults;
        replaced = false;
        if (!streaming()) tools.syncMutations();
        var context = context();
        var element = result.evaluateRoot(context);
        frame = program.trackTruncation(element, context);
        placedUnknown = showsUnknown ? unknownSlots.place(element, result, program.shown(), frame) : Set.of();
        references(result.getMeta().getUnresolved());
        content = Content.shows(element, library, store);
        if (!streaming()) tools.sync();
        errors.addAll(tools.errors.values());
        errors.addAll(actionErrors);
        rendering = true;
        try {
            Node root = reconciler.reconcile(element == null ? null : Values.node(element, "root", library, frame));
            if (!streaming()) edits.finish(this);
            return root;
        } finally {
            rendering = false;
        }
    }

    /**
     * §5.1 and §7: the parser declares every {@code $name} the program uses without declaring
     * with the default null. That null applies only to a name the store has no value for.
     * lang-core lets it replace a value that still equals an earlier declared default, so a patch
     * that deletes {@code $a = "keep"} while the program still reads {@code $a} would turn it into
     * null. Here the store keeps the value, as the spec says: defaults apply only when the
     * variable has no value yet, and deleting a declaration never deletes its store key. An
     * explicit declaration, including {@code $a = null}, still replaces an untouched default.
     * Only complete texts are checked, so streaming costs nothing extra.
     */
    private OpenUIObject withoutAutoDeclared(OpenUIObject defaults) {
        var held = store.getSnapshot();
        List<kotlin.Pair<String, OpenUIValue>> kept = null;
        var keys = defaults.getKeys();
        for (int i = 0; i < keys.size(); i++) {
            String key = keys.get(i);
            OpenUIValue value = defaults.get(key);
            boolean skip = value != null && value.isNull() && held.get(key) != null && !definitions().defines(key);
            if (skip && kept == null) {
                kept = new ArrayList<>(keys.size());
                for (int j = 0; j < i; j++) kept.add(new kotlin.Pair<>(keys.get(j), defaults.get(keys.get(j))));
            } else if (!skip && kept != null) kept.add(new kotlin.Pair<>(key, value));
        }
        return kept == null ? defaults : new OpenUIObject(kept);
    }

    private static OpenUIError parseException(RuntimeException failure) {
        String reason = failure.getMessage() == null ? failure.toString() : failure.getMessage();
        return new OpenUIError(OpenUIErrorSource.Parser, OpenUIErrorCode.ParseException,
                "Parser crashed: " + reason, null, null, null, null,
                "The response may contain syntax the parser cannot handle", null);
    }

    /**
     * §2.3: a reference that closes a cycle is unresolved at that point. It goes into the
     * parse metadata, not the error list, so {@code unresolved} is exactly what the parser
     * reports, and fixture {@code evaluation/003-ref-cycle} expects. Once the text is complete,
     * {@code cyclic} also names every statement on such a cycle, as an additional view. While
     * streaming a name may still be defined later, so nothing is classified until the end.
     */
    private void references(List<String> reported) {
        unresolved = reported.stream().sorted().toList();
        cyclic = List.of();
        if (reported.isEmpty() || streaming()) return;
        var members = new TreeSet<String>();
        for (var cycle : definitions().cycles(reported)) members.addAll(cycle);
        cyclic = List.copyOf(members);
    }

    /** Statements of the current text, read once per parse. */
    Definitions definitions() {
        if (parsed != result()) {
            parsed = result();
            definitions = Definitions.of(program.source());
        }
        return definitions;
    }

    /**
     * What {@code @Run(id)} names in the current program: the kind of statement and its source,
     * ignoring layout and comments. Null when id names no query or mutation. Only a change to the
     * program changes it, so a sequence that sets state its tool reads still runs that tool.
     */
    String target(String id) {
        var result = result();
        if (result == null) return null;
        String kind = result.getMutationStatements().stream().anyMatch(m -> m.getStatementId().equals(id)) ? "mutation"
                : result.getQueryStatements().stream().anyMatch(q -> q.getStatementId().equals(id)) ? "query" : null;
        return kind == null ? null : kind + "\n" + definitions().source(id);
    }

    void renderError(UINode ui, Exception error) {
        errors.add(new OpenUIError(OpenUIErrorSource.Runtime, OpenUIErrorCode.RenderError,
                error.toString(), null, ui.type(), ui.key(), null, null, null));
    }

    private long editRevision;

    /** Counts actual component and action writes, excluding host restoration and declarations. */
    public long editRevision() { return editRevision; }

    void write(String name, OpenUIValue value, boolean pristine) {
        if (store.set(name, value, pristine)) {
            editRevision++;
            if (!rendering) edits.userWrite(name);
            markEdit();
            changed();
        }
    }

    void markEdit() {
        // Components also populate absent field defaults during reconciliation.
        if (!rendering) edited = true;
    }

    public boolean takeEdit() {
        boolean pending = edits.moved(this) || edited;
        edited = false;
        return pending;
    }

    Map<String, Object> pageState() {
        var values = new LinkedHashMap<>(state());
        reconciler.formNames().forEach(values::remove);
        return Collections.unmodifiableMap(values);
    }

    /**
     * Run a component's action, or send {@code label} when it has none.
     * {@code props} are the component's current props, or null for a plain message, and
     * {@code safety} the verdicts of the frame they come from. {@code item} is a card block's
     * item context, or null, and is judged by the same safety checks.
     */
    void dispatch(ActionRef action, String label, Fields fields, Props props, Safety safety,
                  Map<String, Object> item) {
        if (streaming() || result() == null) return;
        String problem = result() != rendered ? "the program changed before it was shown"
                : !safe(action, label, props, safety) ? "of an incomplete or invalid action or unterminated string"
                : (Object) truncatedMutation(action) instanceof String id ? "mutation " + id + " would send an unterminated string"
                : null;
        if (problem != null) {
            actionErrors.add(new OpenUIError(OpenUIErrorSource.Runtime, OpenUIErrorCode.RuntimeError,
                    "Action skipped because " + problem, null, null, null, null, null, null));
            changed();
            return;
        }
        if (action == null) {
            if (!fields.validate()) changed();
            else if (label != null) emit("continue_conversation", label, Map.of(), fields);
            return;
        }
        if (action instanceof Values.Legacy legacy) {
            legacy(legacy, label, fields, safety, item);
            return;
        }
        if (!(action instanceof Plan plan)) return;
        var steps = plan.value().getSteps();
        // Capture what each @Run names now. A patch while a mutation runs may redefine a later
        // target, and the sequence must not run a different operation in its place.
        var targets = new HashMap<String, String>();
        for (var step : steps) if (step instanceof ActionStep.Run run) targets.putIfAbsent(run.getStatementId(),
                target(run.getStatementId()));
        run(steps, 0, fields, null, targets, plan.frame(), item);
    }

    /**
     * A legacy action object, as lang-core's v0.1 path runs it: the form is validated as for a
     * button with no action, then one event goes out with the component's label as its message.
     * open_url goes through the URL policy like {@code @OpenUrl}. A type that names one of the
     * library's custom actions does nothing, as in the reference, since only a real {@code @Name(...)}
     * call may run one; that is reported so the generator can be told.
     */
    private void legacy(Values.Legacy action, String label, Fields fields, Safety safety, Map<String, Object> item) {
        var custom = LangInternals.actionSchemas(library);
        if (custom != null && custom.get(action.type()) != null) {
            actionErrors.add(new OpenUIError(OpenUIErrorSource.Runtime, OpenUIErrorCode.RuntimeError,
                    "Action skipped because the action object {type: \"" + action.type() + "\"} names a custom action",
                    null, null, null, null, "Call it as @" + action.type() + "(...)", null));
            changed();
            return;
        }
        if (!fields.validate()) {
            changed();
            return;
        }
        var params = new LinkedHashMap<String, Object>(action.params());
        params.putAll(present(item));
        if (action.type().equals("open_url")) {
            if (params.get("url") instanceof String url) open(url, fields, safety);
            return;
        }
        emit(action.type(), label == null ? "" : label, Collections.unmodifiableMap(params), fields);
    }

    // A mutation the action runs whose arguments hold the string the end of the text left open.
    private String truncatedMutation(ActionRef action) {
        if (!(action instanceof Plan plan)) return null;
        for (var step : plan.value().getSteps()) {
            if (step instanceof ActionStep.Run run && run.getRefType() == RefType.Mutation
                    && program.truncatedArgs(run.getStatementId(), context())) return run.getStatementId();
        }
        return null;
    }

    /**
     * Judges an action by the frame that produced it. A component keeps the props of the last
     * frame in which it updated, and skips a frame only when its props and their verdicts are
     * unchanged, so those verdicts hold for the frame shown now. A handler the component kept
     * from an earlier frame is also checked against its current props.
     */
    private static boolean safe(ActionRef action, String label, Props props, Safety safety) {
        if (action == null) {
            // A null action takes the component's default (§6.3), as react-ui's Button does. Only an
            // action the probe found unfinished or misspelled (Program.trackTruncation) blocks it.
            boolean missing = props instanceof Values.Properties p && safety.missingAction(p.element());
            return !missing && !safety.truncated(label);
        }
        if (action instanceof Values.Legacy legacy) {
            // Like the default action, and no string it sends may be one the end of the text cut off.
            return !safety.truncated(label) && legacy.params().values().stream()
                    .noneMatch(value -> value instanceof String text && safety.truncated(text));
        }
        if (!(action instanceof Plan plan)) return true;
        if (plan.frame().unsafe(plan.value())) return false;
        return plan.frame() == safety || !(props instanceof Values.Properties p) || !p.reachesUnsafe();
    }

    /** A step that submits the form: a message, a custom action or a mutation run, as react-ui counts them. */
    private static boolean submits(ActionStep step) {
        return step instanceof ActionStep.ContinueConversation || step instanceof ActionStep.Custom
                || step instanceof ActionStep.Run run && run.getRefType() == RefType.Mutation;
    }

    /**
     * §6.3: steps run in order, and a mutation suspends the rest until it succeeds.
     * The form is validated right before the first step that submits it, so the @Set and @Reset
     * steps before that one count (§5.4, §6.3 form state timing). If a field fails, that step and
     * the rest do not run; the steps before it have already run.
     * A target that a patch removed or redefined since the sequence started is skipped with a
     * diagnostic and the steps after it still run. A running mutation that a patch removed or
     * redefined discards its result and ends the sequence, also with a diagnostic.
     */
    private void run(List<ActionStep> steps, int start, Fields fields, String awaited, Map<String, String> targets,
                     Safety safety, Map<String, Object> item) {
        for (int i = start; i < steps.size(); i++) {
            var step = steps.get(i);
            if (submits(step) && steps.subList(0, i).stream().noneMatch(Session::submits) && !fields.validate()) {
                changed();
                return;
            }
            if (step instanceof ActionStep.SetState set) {
                int before = actionErrors.size();
                write(set.getTarget(), result().evaluate(set.getValueAst(), actionContext()), false);
                if (actionErrors.size() != before) changed();
            } else if (step instanceof ActionStep.Reset reset) {
                for (String name : reset.getTargets())
                    write(name, Objects.requireNonNullElse(result().getStateDeclarations().get(name), NIL), true);
            } else if (step instanceof ActionStep.Run run) {
                // Resolve the target against the current program. A patch may have removed or
                // redefined it while an earlier mutation in this sequence was running.
                String id = run.getStatementId();
                String now = target(id);
                if (now == null) {
                    skipped(id, "no longer exists", 1, awaited);
                    continue;
                }
                String then = targets.get(id);
                if (!now.equals(then)) {
                    skipped(id, then == null ? "was defined after the action started"
                            : !kind(then).equals(kind(now)) ? "now names a " + kind(now) + ", not the " + kind(then) + " it named"
                            : "was redefined after the action started", 1, awaited);
                    continue;
                }
                if (kind(now).equals("mutation")) {
                    int next = i + 1;
                    long started = epoch;
                    tools.mutate(id, now, () -> {
                        if (epoch == started) run(steps, next, fields, id, targets, safety, item);
                    }, reason -> {
                        if (epoch == started) skipped(id, reason + " while it was running",
                                steps.size() - next, id);
                    });
                    return;
                }
                tools.invalidate(id);
                changed();
            } else if (step instanceof ActionStep.ContinueConversation send) {
                Object context = withItem(unwrap(send.getContext()), item);
                emit("continue_conversation", send.getMessage(),
                        context == null ? Map.of() : Map.of("context", context), fields);
            } else if (step instanceof ActionStep.OpenUrl open) {
                open(open.getUrl(), fields, safety);
            } else if (step instanceof ActionStep.Custom custom) {
                var params = map(custom.getParams());
                if ("open_url".equals(custom.getName())) {
                    if (params.get("url") instanceof String url) open(url, fields, safety);
                } else emit(custom.getName(), "", params, fields);
            }
        }
    }

    /** Upstream withItemContext: the item, without empty fields, follows any existing context. */
    private static Object withItem(Object context, Map<String, Object> item) {
        var present = present(item);
        if (present.isEmpty()) return context;
        String suffix = "Selected item: " + json(present);
        if (context == null) return suffix;
        return (context instanceof String text ? text : json(context)) + "\n" + suffix;
    }

    /** The fields of a card block's item that have a value, in order; none for no item. */
    private static Map<String, Object> present(Map<String, Object> item) {
        var present = new LinkedHashMap<String, Object>();
        if (item != null) item.forEach((key, value) -> { if (value != null) present.put(key, value); });
        return present;
    }

    /** JSON.stringify for the plain values an item context holds. */
    static String json(Object value) {
        if (value == null) return "null";
        if (value instanceof Boolean) return value.toString();
        if (value instanceof Number n) {
            double d = n.doubleValue();
            return d == Math.rint(d) && !Double.isInfinite(d) && Math.abs(d) < 1e15
                    ? Long.toString((long) d) : Double.toString(d);
        }
        if (value instanceof Map<?, ?> map) {
            var out = new StringJoiner(",", "{", "}");
            map.forEach((k, v) -> out.add(json(String.valueOf(k)) + ":" + json(v)));
            return out.toString();
        }
        if (value instanceof Collection<?> list) {
            var out = new StringJoiner(",", "[", "]");
            list.forEach(v -> out.add(json(v)));
            return out.toString();
        }
        var sb = new StringBuilder("\"");
        for (char c : value.toString().toCharArray()) {
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
                }
            }
        }
        return sb.append('"').toString();
    }

    private static String kind(String target) { return target.substring(0, target.indexOf('\n')); }

    private void skipped(String id, String reason, int count, String awaited) {
        String message = "@Run(" + id + ") " + reason + "; " + (count == 0 ? "its result was discarded"
                : count + " action" + (count == 1 ? "" : "s") + " skipped");
        String hint = awaited == null ? null : "The program changed while mutation " + awaited + " was running";
        actionErrors.add(new OpenUIError(OpenUIErrorSource.Runtime, OpenUIErrorCode.RuntimeError,
                message, id, null, null, null, hint, null));
        changed();
    }

    /** Open a URL a component shows, judged by the frame its props come from. */
    void openUrl(String url, Fields fields, Safety safety) {
        if (result() == rendered) open(url, fields, safety);
    }

    private void open(String url, Fields fields, Safety safety) {
        if (streaming() || safety.truncated(url) || !isAllowedUrl(url)) return;
        emit("open_url", "", Map.of("url", url.trim()), fields);
    }

    boolean isAllowedUrl(String text) {
        if (text == null || text.isBlank()) return false;
        String trimmed = text.trim();
        return urlPolicy != null ? urlPolicy.test(trimmed) : webUrl(trimmed);
    }

    private void emit(String type, String message, Map<String, Object> params, Fields fields) {
        listener.accept(new ActionEvent(type, message, params, fields.formName(), fields.payload()));
    }

    private static boolean webUrl(String text) {
        try {
            URI uri = URI.create(text);
            return uri.getHost() != null && ("https".equalsIgnoreCase(uri.getScheme())
                    || "http".equalsIgnoreCase(uri.getScheme()));
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }
}
