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
    private List<OpenUIError> cycleErrors = List.of();
    private ParseResult parsed;
    private Definitions definitions;
    private boolean content;
    private Program program;
    private Reconciler reconciler;
    private Predicate<String> urlPolicy;
    private final Map<String, OpenUIValue> restoredForms = new LinkedHashMap<>();
    private OpenUIObject declarations;
    private boolean edited;
    private boolean rendering;
    StreamingEdits edits;
    Store store;
    Theme theme = Themes.LIGHT;

    public Session(Library library, ComponentRegistry registry, Runnable invalidate, Consumer<ActionEvent> listener) {
        this.library = Catalog.forRenderer(Objects.requireNonNull(library));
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
        reconciler = new Reconciler(this, registry);
    }

    public void push(String delta) {
        // Before the first parse the fresh store may already contain restored values.
        if (!streaming() && result() != null) reset();
        program.push(delta);
    }

    public void finish() { program.finish(); }
    public void set(String text) {
        if (streaming() || !text.equals(program.text())) endPrograms();
        program.set(text);
    }
    public void patch(String patch) { program.patch(patch); }
    public String text() { return program.text(); }
    public boolean streaming() { return program.streaming(); }
    public void theme(Theme value) { theme = value; }
    public void urlPolicy(Predicate<String> policy) { this.urlPolicy = policy; }
    public void provider(ToolProvider value) { tools.provider(value); }
    public void polling(boolean value) { tools.polling(value); }
    public Map<String, Object> state() {
        if (rendering) reconciler.watchHostSnapshot();
        return map(store.getSnapshot());
    }

    /** Freeze input on submission, then update whichever store is current at execution. */
    public Runnable stateUpdate(Map<String, ?> values) {
        var edits = new LinkedHashMap<String, OpenUIValue>();
        values.forEach((key, value) -> edits.put(Objects.requireNonNull(key), of(value)));
        return () -> edits.forEach((key, value) -> {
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

    boolean truncated(String value) { return program.truncated(value); }

    private void endPrograms() {
        epoch++;
        actionErrors.clear();
    }

    /** Most recent parser output, before evaluation. */
    public ParseResult result() { return program.result(); }
    void changed() { invalidate.run(); }

    EvaluationContext context() {
        return new EvaluationContext(store.getSnapshot(), tools.data, tools.mutations,
                error -> { errors.add(error); return Unit.INSTANCE; }, null);
    }

    public Node render() {
        errors.clear();
        var result = result();
        if (result == null) {
            unresolved = List.of();
            cyclic = List.of();
            content = false;
            return null;
        }
        errors.addAll(result.getMeta().getErrors());
        var defaults = result.getStateDeclarations();
        store.initialize(defaults, EMPTY);
        if (!restoredForms.isEmpty() && !defaults.equals(declarations)) {
            restoredForms.forEach((key, value) -> store.set(key, value, false));
        }
        declarations = defaults;
        var context = context();
        var element = result.evaluateRoot(context);
        program.trackTruncation(element, context);
        references(result.getMeta().getUnresolved());
        errors.addAll(cycleErrors);
        content = Content.shows(element, library, store);
        if (!streaming()) tools.sync();
        errors.addAll(tools.errors.values());
        errors.addAll(actionErrors);
        rendering = true;
        try {
            Node root = reconciler.reconcile(element == null ? null : Values.node(element, "root", library, program.openInput()));
            if (!streaming()) edits.finish(this);
            return root;
        } finally {
            rendering = false;
        }
    }

    /**
     * The parser reports a name that closes a reference cycle as unresolved, although it is
     * defined. Once the text is complete, report such names as a cycle instead. While streaming,
     * a name may still be defined later, so every reported name stays unresolved until the end.
     */
    private void references(List<String> reported) {
        cyclic = List.of();
        cycleErrors = List.of();
        if (reported.isEmpty() || streaming()) {
            unresolved = reported.stream().sorted().toList();
            return;
        }
        var members = new TreeSet<String>();
        var problems = new ArrayList<OpenUIError>();
        for (var cycle : definitions().cycles(reported)) {
            members.addAll(cycle);
            problems.add(new OpenUIError(OpenUIErrorSource.Runtime, OpenUIErrorCode.RuntimeError,
                    "Reference cycle: " + String.join(" → ", cycle), cycle.get(0), null, null, null,
                    "Each of these statements needs itself to resolve, so none renders. Break the cycle.", null));
        }
        unresolved = reported.stream().filter(name -> !members.contains(name)).sorted().toList();
        cyclic = List.copyOf(members);
        cycleErrors = List.copyOf(problems);
    }

    /** Statements of the current text, read once per parse. */
    Definitions definitions() {
        if (parsed != result()) {
            parsed = result();
            definitions = Definitions.of(program.text());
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
            markEdit();
            changed();
        }
    }

    void userEdit() { edited = true; }

    void markEdit() {
        // Components also populate absent field defaults during reconciliation.
        if (!rendering) edited = true;
    }

    public boolean takeEdit() {
        boolean pending = edited;
        edited = false;
        return pending;
    }

    Map<String, Object> pageState() {
        var values = new LinkedHashMap<>(state());
        reconciler.formNames().forEach(values::remove);
        return Collections.unmodifiableMap(values);
    }

    void dispatch(ActionRef action, String label, Fields fields, Props props) {
        dispatch(action, label, fields, props, null);
    }

    /** {@code item} is a card block's per-item context, or null. */
    void dispatch(ActionRef action, String label, Fields fields, Props props, Map<String, Object> item) {
        if (streaming() || result() == null) return;
        boolean missing = action == null && props instanceof Values.Properties p
                && (p.element().getProps().getKeys().contains("action") || program.missingAction(p.element()));
        if (missing || (action == null && truncated(label))
                || action instanceof Plan candidate && program.truncated(candidate.value())) {
            actionErrors.add(new OpenUIError(OpenUIErrorSource.Runtime, OpenUIErrorCode.RuntimeError,
                    "Action skipped because of an incomplete or invalid action or unterminated string",
                    null, null, null, null, null, null));
            changed();
            return;
        }
        if (action == null) {
            if (!fields.validate()) changed();
            else if (label != null) emit("continue_conversation", label, Map.of(), fields);
            return;
        }
        if (!(action instanceof Plan plan)) return;
        var steps = plan.value().getSteps();
        boolean submits = steps.stream().anyMatch(step -> step instanceof ActionStep.ContinueConversation
                || step instanceof ActionStep.Custom
                || step instanceof ActionStep.Run run && run.getRefType() == RefType.Mutation);
        if (submits && !fields.validate()) {
            changed();
            return;
        }
        // Capture what each @Run names now. A patch while a mutation runs may redefine a later
        // target, and the sequence must not run a different operation in its place.
        var targets = new HashMap<String, String>();
        for (var step : steps) if (step instanceof ActionStep.Run run) targets.putIfAbsent(run.getStatementId(),
                target(run.getStatementId()));
        run(steps, 0, fields, null, targets, item);
    }

    /**
     * §6.3: steps run in order, and a mutation suspends the rest until it succeeds.
     * A target that a patch removed or redefined since the sequence started is skipped with a
     * diagnostic and the steps after it still run. A running mutation that a patch removed or
     * redefined discards its result and ends the sequence, also with a diagnostic.
     */
    private void run(List<ActionStep> steps, int start, Fields fields, String awaited, Map<String, String> targets,
                     Map<String, Object> item) {
        for (int i = start; i < steps.size(); i++) {
            var step = steps.get(i);
            if (step instanceof ActionStep.SetState set) {
                write(set.getTarget(), result().evaluate(set.getValueAst(), context()), false);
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
                        if (epoch == started) run(steps, next, fields, id, targets, item);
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
                openUrl(open.getUrl(), fields);
            } else if (step instanceof ActionStep.Custom custom) {
                var params = map(custom.getParams());
                if ("open_url".equals(custom.getName())) {
                    if (params.get("url") instanceof String url) openUrl(url, fields);
                } else emit(custom.getName(), "", params, fields);
            }
        }
    }

    /** Upstream withItemContext: the item, without empty fields, follows any existing context. */
    private static Object withItem(Object context, Map<String, Object> item) {
        if (item == null) return context;
        var present = new LinkedHashMap<String, Object>();
        item.forEach((key, value) -> { if (value != null) present.put(key, value); });
        if (present.isEmpty()) return context;
        String suffix = "Selected item: " + json(present);
        if (context == null) return suffix;
        return (context instanceof String text ? text : json(context)) + "\n" + suffix;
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

    void openUrl(String url, Fields fields) {
        if (streaming() || truncated(url) || !isAllowedUrl(url)) return;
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
