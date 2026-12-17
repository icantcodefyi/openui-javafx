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
    private boolean content;
    private Program program;
    private Reconciler reconciler;
    private Predicate<String> urlPolicy;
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
        store = new Store();
        program = new Program(library);
        reconciler = new Reconciler(this, registry);
    }

    public void push(String delta) {
        if (!streaming()) reset();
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
    public Map<String, Object> state() { return map(store.getSnapshot()); }
    public Map<String, Object> status() { return tools.status(); }
    public List<OpenUIError> errors() { return streaming() ? List.of() : List.copyOf(errors); }
    /** Sorted names the program references without defining, as of the last render. */
    public List<String> unresolved() { return unresolved; }
    /** Whether the last render produced at least one element that shows something. */
    public boolean hasContent() { return content; }
    /** Whether the parser reported the current program as incomplete. */
    public boolean incomplete() { return result() != null && result().getMeta().getIncomplete(); }

    boolean truncated(String value) { return program.truncated(value); }

    private void endPrograms() {
        epoch++;
        actionErrors.clear();
    }

    ParseResult result() { return program.result(); }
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
            content = false;
            return null;
        }
        errors.addAll(result.getMeta().getErrors());
        store.initialize(result.getStateDeclarations(), EMPTY);
        var element = result.evaluateRoot(context());
        unresolved = result.getMeta().getUnresolved().stream().sorted().toList();
        content = Content.shows(element, library);
        if (!streaming()) tools.sync();
        errors.addAll(tools.errors.values());
        errors.addAll(actionErrors);
        return reconciler.reconcile(element == null ? null : Values.node(element, "root", library));
    }

    void renderError(UINode ui, Exception error) {
        errors.add(new OpenUIError(OpenUIErrorSource.Runtime, OpenUIErrorCode.RenderError,
                error.toString(), null, ui.type(), ui.key(), null, null, null));
    }

    void write(String name, OpenUIValue value, boolean pristine) {
        if (store.set(name, value, pristine)) changed();
    }

    Map<String, Object> pageState() {
        var values = new LinkedHashMap<>(state());
        reconciler.formNames().forEach(values::remove);
        return Collections.unmodifiableMap(values);
    }

    void dispatch(ActionRef action, String label, Fields fields) {
        if (streaming() || result() == null) return;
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
        run(steps, 0, fields, null);
    }

    /** §6.3: steps run in order, and a mutation suspends the rest until it succeeds. */
    private void run(List<ActionStep> steps, int start, Fields fields, String awaited) {
        for (int i = start; i < steps.size(); i++) {
            var step = steps.get(i);
            if (step instanceof ActionStep.SetState set) {
                write(set.getTarget(), result().evaluate(set.getValueAst(), context()), false);
            } else if (step instanceof ActionStep.Reset reset) {
                for (String name : reset.getTargets())
                    write(name, Objects.requireNonNullElse(result().getStateDeclarations().get(name), NIL), true);
            } else if (step instanceof ActionStep.Run run) {
                // Resolve the target against the current program. A patch may have
                // removed it while an earlier mutation in this sequence was running.
                String id = run.getStatementId();
                var current = result();
                if (current.getMutationStatements().stream().anyMatch(m -> m.getStatementId().equals(id))) {
                    int next = i + 1;
                    long started = epoch;
                    tools.mutate(id, () -> {
                        if (epoch == started) run(steps, next, fields, id);
                    }, () -> {
                        if (epoch == started) skipped(id, "removed while it was running",
                                steps.size() - next, id);
                    });
                    return;
                }
                if (current.getQueryStatements().stream().noneMatch(q -> q.getStatementId().equals(id))) {
                    skipped(id, "no longer exists", 1, awaited);
                    continue;
                }
                tools.invalidate(id);
                changed();
            } else if (step instanceof ActionStep.ContinueConversation send) {
                Object context = unwrap(send.getContext());
                emit("continue_conversation", send.getMessage(),
                        context == null ? Map.of() : Map.of("context", context), fields);
            } else if (step instanceof ActionStep.OpenUrl open && isAllowedUrl(open.getUrl())) {
                emit("open_url", "", Map.of("url", open.getUrl().trim()), fields);
            } else if (step instanceof ActionStep.Custom custom) {
                emit(custom.getName(), "", map(custom.getParams()), fields);
            }
        }
    }

    private void skipped(String id, String reason, int count, String awaited) {
        String message = "@Run(" + id + ") " + reason + "; " + (count == 0 ? "its result was discarded"
                : count + " action" + (count == 1 ? "" : "s") + " skipped");
        String hint = awaited == null ? null : "The program changed while mutation " + awaited + " was running";
        actionErrors.add(new OpenUIError(OpenUIErrorSource.Runtime, OpenUIErrorCode.RuntimeError,
                message, id, null, null, null, hint, null));
        changed();
    }

    void openUrl(String url, Fields fields) {
        if (streaming() || !isAllowedUrl(url)) return;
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
