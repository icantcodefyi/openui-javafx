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
        store = new Store();
        program = new Program(library);
        reconciler = new Reconciler(this, registry);
    }

    public void push(String delta) {
        if (!streaming()) reset();
        program.push(delta);
    }

    public void finish() { program.finish(); }
    public void set(String text) { program.set(text); }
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

    ParseResult result() { return program.result(); }
    void changed() { invalidate.run(); }

    EvaluationContext context() {
        return new EvaluationContext(store.getSnapshot(), tools.data, tools.mutations,
                error -> { errors.add(error); return Unit.INSTANCE; }, null);
    }

    public Node render() {
        errors.clear();
        var result = result();
        if (result == null) return null;
        errors.addAll(result.getMeta().getErrors());
        store.initialize(result.getStateDeclarations(), EMPTY);
        var element = result.evaluateRoot(context());
        if (!streaming()) tools.sync();
        errors.addAll(tools.errors.values());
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
        run(steps, 0, fields);
    }

    private void run(List<ActionStep> steps, int start, Fields fields) {
        for (int i = start; i < steps.size(); i++) {
            var step = steps.get(i);
            if (step instanceof ActionStep.SetState set) {
                write(set.getTarget(), result().evaluate(set.getValueAst(), context()), false);
            } else if (step instanceof ActionStep.Reset reset) {
                for (String name : reset.getTargets())
                    write(name, Objects.requireNonNullElse(result().getStateDeclarations().get(name), NIL), true);
            } else if (step instanceof ActionStep.Run run) {
                if (run.getRefType() == RefType.Mutation) {
                    int next = i + 1;
                    tools.mutate(run.getStatementId(), () -> run(steps, next, fields));
                    return;
                }
                tools.invalidate(run.getStatementId());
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
