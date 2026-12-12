package dev.openuifx.examples;

import com.openui.lang.ActionStep;
import com.openui.lang.EvaluationContext;
import com.openui.lang.Library;
import com.openui.lang.OpenUIActionPlanValue;
import com.openui.lang.OpenUIArray;
import com.openui.lang.OpenUIElement;
import com.openui.lang.OpenUIObject;
import com.openui.lang.OpenUIValue;
import com.openui.lang.ParseResult;
import com.openui.lang.ReactiveAssign;
import com.openui.lang.StreamParser;
import dev.openuifx.api.ActionRef;
import dev.openuifx.api.Binding;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FormScope;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.Props;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.Theme;
import dev.openuifx.api.UINode;
import dev.openuifx.components.StandardComponents;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Consumer;

/**
 * Self-contained OpenUI Lang streaming renderer powered by {@code com.openui:openui-lang:1.3.0}
 * and {@link StandardComponents}. Serves as the compile-guarded {@link OpenUIViewSurface}
 * implementation for {@link Playground} until {@code openui-fx}'s {@code OpenUIView} lands.
 */
public final class EmbeddedOpenUIView extends StackPane implements OpenUIViewSurface {

    private static final String LIBRARY_JSON_RESOURCE = "/dev/openuifx/examples/examples-library.json";

    private final Library library;
    private final ComponentRegistry registry;
    private final Map<String, Node> mounted = new LinkedHashMap<>();
    private final Map<String, OpenUIValue> stateStore = new LinkedHashMap<>();
    private final Map<String, FormScopeImpl> forms = new LinkedHashMap<>();

    private StreamParser streamParser;
    private ParseResult lastResult;
    private boolean streaming;
    private boolean darkMode;
    private Consumer<AssistantEvent> assistantListener;
    private BiFunction<String, Map<String, Object>, Object> toolProvider;
    private Consumer<String> eventLogListener;

    public EmbeddedOpenUIView() {
        this.registry = StandardComponents.createRegistry();
        this.library = Library.Companion.fromJson(loadSpecJson(), Collections.emptyMap());
        this.streamParser = library.stream();
        getStyleClass().add("openui-view-canvas");
        setPadding(new Insets(16));
    }

    @Override
    public Region asNode() {
        return this;
    }

    @Override
    public void push(String delta) {
        if (delta == null || delta.isEmpty()) return;
        streaming = true;
        lastResult = streamParser.push(delta, false);
        seedInitialState(lastResult);
        renderCurrent();
    }

    @Override
    public void finish() {
        streaming = false;
        lastResult = streamParser.finish();
        seedInitialState(lastResult);
        renderCurrent();
    }

    @Override
    public void reset() {
        streaming = false;
        streamParser = library.stream();
        lastResult = null;
        mounted.clear();
        stateStore.clear();
        forms.clear();
        getChildren().clear();
    }

    @Override
    public void setAssistantListener(Consumer<AssistantEvent> listener) {
        this.assistantListener = listener;
    }

    @Override
    public void setToolProvider(BiFunction<String, Map<String, Object>, Object> toolProvider) {
        this.toolProvider = toolProvider;
    }

    @Override
    public void setDarkMode(boolean dark) {
        this.darkMode = dark;
        renderCurrent();
    }

    @Override
    public void setEventLogListener(Consumer<String> logListener) {
        this.eventLogListener = logListener;
    }

    /** Renders a pre-built UINode directly (used by the 82-Component Gallery mode). */
    public void renderDirect(UINode rootNode) {
        streaming = false;
        mounted.clear();
        ContextImpl ctx = new ContextImpl(null);
        Node rendered = ctx.render(rootNode);
        if (rendered != null) {
            getChildren().setAll(rendered);
        } else {
            getChildren().clear();
        }
    }

    private void seedInitialState(ParseResult result) {
        if (result == null) return;
        OpenUIObject decls = result.getStateDeclarations();
        if (decls == null) return;
        for (String key : decls.getKeys()) {
            stateStore.putIfAbsent(key, decls.get(key));
        }
    }

    private EvaluationContext buildEvalContext() {
        List<kotlin.Pair<String, OpenUIValue>> pairs = new ArrayList<>(stateStore.size());
        for (Map.Entry<String, OpenUIValue> e : stateStore.entrySet()) {
            pairs.add(new kotlin.Pair<>(e.getKey(), e.getValue() != null ? e.getValue() : OpenUIValue.Companion.getNULL()));
        }
        OpenUIObject stateObj = new OpenUIObject(pairs);
        return new EvaluationContext(stateObj, Map.of(), Map.of(), err -> kotlin.Unit.INSTANCE, Collections.emptySet());
    }

    private void renderCurrent() {
        if (lastResult == null || !lastResult.getHasRoot()) return;
        OpenUIElement rootEl = lastResult.evaluateRoot(buildEvalContext());
        if (rootEl == null) return;

        UINode rootNode = toUINode(rootEl, "root");
        ContextImpl ctx = new ContextImpl(null);
        Node fxRoot = ctx.render(rootNode);
        if (fxRoot != null) {
            if (getChildren().size() != 1 || getChildren().get(0) != fxRoot) {
                getChildren().setAll(fxRoot);
            }
        }
    }

    private UINode toUINode(OpenUIElement el, String path) {
        String id = el.getStatementId() != null && !el.getStatementId().isEmpty()
                ? el.getStatementId()
                : path;
        Map<String, Object> converted = new LinkedHashMap<>();
        OpenUIObject rawProps = el.getProps();
        if (rawProps != null) {
            for (String key : rawProps.getKeys()) {
                OpenUIValue v = rawProps.get(key);
                converted.put(key, convertValue(v, id + "." + key));
            }
        }
        return new UINode(el.getTypeName(), id, new SimpleProps(converted));
    }

    private Object convertValue(OpenUIValue val, String path) {
        if (val == null || val.isNull()) return null;
        if (val instanceof OpenUIElement el) {
            return toUINode(el, path);
        }
        if (val instanceof ReactiveAssign ra) {
            return new Binding(ra.getTarget());
        }
        if (val instanceof OpenUIActionPlanValue plan) {
            return new PlanActionRef(plan);
        }
        if (val instanceof OpenUIArray arr) {
            List<Object> list = new ArrayList<>(arr.getSize());
            for (int i = 0; i < arr.getSize(); i++) {
                list.add(convertValue(arr.get(i), path + "[" + i + "]"));
            }
            return list;
        }
        if (val instanceof OpenUIObject obj) {
            Map<String, Object> map = new LinkedHashMap<>();
            for (String k : obj.getKeys()) {
                map.put(k, convertValue(obj.get(k), path + "." + k));
            }
            return map;
        }
        if (val.stringOrNull() != null) return val.stringOrNull();
        if (val.numberOrNull() != null) return val.numberOrNull();
        if (val.boolOrNull() != null) return val.boolOrNull();
        return val.toJsString();
    }

    private Object unwrapToJava(OpenUIValue val) {
        return convertValue(val, "state");
    }

    private OpenUIValue wrapFromJava(Object val) {
        if (val == null) return OpenUIValue.Companion.getNULL();
        if (val instanceof OpenUIValue ov) return ov;
        if (val instanceof String s) return OpenUIValue.Companion.of(s);
        if (val instanceof Boolean b) return OpenUIValue.Companion.of(b);
        if (val instanceof Number n) return OpenUIValue.Companion.of(n.doubleValue());
        if (val instanceof List<?> l) {
            List<OpenUIValue> items = new ArrayList<>(l.size());
            for (Object o : l) items.add(wrapFromJava(o));
            return new OpenUIArray(items);
        }
        if (val instanceof Map<?, ?> m) {
            List<kotlin.Pair<String, OpenUIValue>> pairs = new ArrayList<>(m.size());
            for (Map.Entry<?, ?> e : m.entrySet()) {
                pairs.add(new kotlin.Pair<>(String.valueOf(e.getKey()), wrapFromJava(e.getValue())));
            }
            return new OpenUIObject(pairs);
        }
        return OpenUIValue.Companion.of(String.valueOf(val));
    }

    private void executeAction(ActionRef ref, FormScopeImpl formScope) {
        if (!(ref instanceof PlanActionRef planRef)) {
            emitLog("Action: " + ref.describe());
            return;
        }
        boolean needsRerender = false;
        for (ActionStep step : planRef.plan.getSteps()) {
            if (step instanceof ActionStep.SetState set) {
                OpenUIValue evaluated = lastResult != null
                        ? lastResult.evaluate(set.getValueAst(), buildEvalContext())
                        : OpenUIValue.Companion.getNULL();
                stateStore.put(set.getTarget(), evaluated);
                emitLog("@Set($" + set.getTarget() + ", " + evaluated.toJsString() + ")");
                needsRerender = true;
            } else if (step instanceof ActionStep.Reset reset) {
                OpenUIObject decls = lastResult != null ? lastResult.getStateDeclarations() : null;
                for (String target : reset.getTargets()) {
                    if (decls != null && decls.get(target) != null) {
                        stateStore.put(target, decls.get(target));
                    } else {
                        stateStore.remove(target);
                    }
                }
                emitLog("@Reset(" + String.join(", ", reset.getTargets()) + ")");
                needsRerender = true;
            } else if (step instanceof ActionStep.ContinueConversation cc) {
                if (formScope != null && !formScope.validate()) {
                    emitLog("Form validation blocked submit — fix highlighted fields");
                    needsRerender = true;
                    continue;
                }
                Map<String, Object> formVals = formScope != null ? Map.copyOf(formScope.values) : Map.of();
                emitLog("@ToAssistant(\"" + cc.getMessage() + "\")"
                        + (formVals.isEmpty() ? "" : " " + formVals));
                if (assistantListener != null) {
                    assistantListener.accept(new AssistantEvent(cc.getMessage(), formVals));
                }
            } else if (step instanceof ActionStep.OpenUrl openUrl) {
                emitLog("@OpenUrl(" + openUrl.getUrl() + ")");
            } else if (step instanceof ActionStep.Custom custom) {
                emitLog("@Custom(" + custom.getName() + ")");
            }
        }
        if (needsRerender) {
            renderCurrent();
        }
    }

    private void emitLog(String msg) {
        if (eventLogListener != null) eventLogListener.accept(msg);
    }

    private static String loadSpecJson() {
        try (InputStream in = EmbeddedOpenUIView.class.getResourceAsStream(LIBRARY_JSON_RESOURCE)) {
            if (in == null) throw new IllegalStateException("Missing " + LIBRARY_JSON_RESOURCE);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    // ── Inner runtime adapters ───────────────────────────────────────────────

    private final class ContextImpl implements RenderContext {
        private final FormScopeImpl activeForm;

        ContextImpl(FormScopeImpl activeForm) {
            this.activeForm = activeForm;
        }

        @Override
        public Node render(UINode child) {
            if (child == null) return null;
            RenderContext childCtx = this;
            if ("Form".equals(child.type())) {
                String formName = child.props().string("name");
                if (formName == null || formName.isBlank()) formName = child.key();
                FormScopeImpl scope = forms.computeIfAbsent(formName, FormScopeImpl::new);
                childCtx = new ContextImpl(scope);
            }

            FxComponent comp = registry.get(child.type()).orElse(null);
            if (comp == null) {
                Label unknown = new Label("[Unknown: " + child.type() + "]");
                unknown.getStyleClass().add("openui-form-hint");
                return unknown;
            }
            String cacheKey = child.type() + "::" + child.key();
            Node existing = mounted.get(cacheKey);
            if (existing != null && comp.update(existing, child, childCtx)) {
                return existing;
            }
            Node created = comp.create(child, childCtx);
            mounted.put(cacheKey, created);
            return created;
        }

        @Override public boolean isStreaming() { return streaming; }

        @Override
        public void dispatch(ActionRef action) {
            executeAction(action, activeForm);
        }

        @Override
        public Object read(Binding binding) {
            return unwrapToJava(stateStore.get(binding.stateName()));
        }

        @Override
        public void write(Binding binding, Object value) {
            stateStore.put(binding.stateName(), wrapFromJava(value));
            renderCurrent();
        }

        @Override public FormScope form() { return activeForm; }

        @Override public Theme theme() { return new ThemeImpl(darkMode); }
    }

    private static final class FormScopeImpl implements FormScope {
        private final String name;
        final Map<String, Object> values = new LinkedHashMap<>();
        final Map<String, Object> rules = new LinkedHashMap<>();
        final Map<String, String> errors = new LinkedHashMap<>();

        FormScopeImpl(String name) { this.name = name; }

        @Override public String formName() { return name; }
        @Override public Object value(String field) { return values.get(field); }
        @Override public void setValue(String field, Object value) {
            values.put(field, value);
            errors.remove(field);
        }
        @Override public String error(String field) { return errors.get(field); }
        @Override public void registerField(String field, Object rulesObj) {
            if (rulesObj != null) rules.put(field, rulesObj);
        }

        boolean validate() {
            errors.clear();
            for (Map.Entry<String, Object> e : rules.entrySet()) {
                if (!(e.getValue() instanceof Map<?, ?> r)) continue;
                String field = e.getKey();
                Object val = values.get(field);
                String str = val == null ? "" : String.valueOf(val).trim();
                if (Boolean.TRUE.equals(r.get("required")) && str.isEmpty()) {
                    errors.put(field, "This field is required");
                } else if (Boolean.TRUE.equals(r.get("email")) && !str.isEmpty() && !str.contains("@")) {
                    errors.put(field, "Enter a valid email address");
                } else if (r.get("minLength") instanceof Number n && str.length() < n.intValue()) {
                    errors.put(field, "Must be at least " + n.intValue() + " characters");
                }
            }
            return errors.isEmpty();
        }
    }

    private record ThemeImpl(boolean dark) implements Theme {
        @Override public String accent() { return dark ? "#3B82F6" : "#2563EB"; }
        @Override public String foreground() { return dark ? "#F8FAFC" : "#0F172A"; }
        @Override public String muted() { return dark ? "#94A3B8" : "#64748B"; }
        @Override public String surface() { return dark ? "#131C31" : "#FFFFFF"; }
        @Override public String border() { return dark ? "#25334A" : "#E2E8F0"; }
        @Override public List<String> palette() {
            return List.of("#3B82F6", "#10B981", "#F59E0B", "#8B5CF6", "#EF4444", "#06B6D4", "#EC4899", "#84CC16");
        }
    }

    private record PlanActionRef(OpenUIActionPlanValue plan) implements ActionRef {
        @Override
        public String describe() {
            if (plan.getSteps().isEmpty()) return "Action([])";
            ActionStep first = plan.getSteps().get(0);
            if (first instanceof ActionStep.ContinueConversation cc) return "ToAssistant(\"" + cc.getMessage() + "\")";
            if (first instanceof ActionStep.SetState s) return "Set($" + s.getTarget() + ")";
            if (first instanceof ActionStep.OpenUrl u) return "OpenUrl(\"" + u.getUrl() + "\")";
            return first.getClass().getSimpleName();
        }
    }

    private record SimpleProps(Map<String, Object> entries) implements Props {
        @Override public boolean has(String name) { return entries.containsKey(name) && entries.get(name) != null; }
        @Override public String string(String name) { return entries.get(name) instanceof String s ? s : null; }
        @Override public Double number(String name) { return entries.get(name) instanceof Number n ? n.doubleValue() : null; }
        @Override public Boolean bool(String name) { return entries.get(name) instanceof Boolean b ? b : null; }
        @Override public Object raw(String name) { return entries.get(name); }
        @Override @SuppressWarnings("unchecked")
        public List<Object> list(String name) { return entries.get(name) instanceof List<?> l ? (List<Object>) l : List.of(); }
        @Override @SuppressWarnings("unchecked")
        public Map<String, Object> map(String name) { return entries.get(name) instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of(); }
        @Override public UINode child(String name) { return entries.get(name) instanceof UINode u ? u : null; }
        @Override public List<UINode> children(String name) {
            if (!(entries.get(name) instanceof List<?> l)) return List.of();
            List<UINode> out = new ArrayList<>();
            for (Object o : l) if (o instanceof UINode u) out.add(u);
            return out;
        }
        @Override public ActionRef action(String name) { return entries.get(name) instanceof ActionRef a ? a : null; }
        @Override public Binding binding(String name) { return entries.get(name) instanceof Binding b ? b : null; }
        @Override public List<String> names() { return List.copyOf(entries.keySet()); }
    }
}
