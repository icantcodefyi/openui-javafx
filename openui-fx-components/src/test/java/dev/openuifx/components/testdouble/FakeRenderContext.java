package dev.openuifx.components.testdouble;

import dev.openuifx.api.ActionRef;
import dev.openuifx.api.Binding;
import dev.openuifx.api.ComponentRegistry;
import dev.openuifx.api.FormScope;
import dev.openuifx.api.FxComponent;
import dev.openuifx.api.RenderContext;
import dev.openuifx.api.Theme;
import dev.openuifx.api.UINode;
import javafx.scene.Node;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Minimal RenderContext + FormScope + Theme test double with keyed node reuse. */
public final class FakeRenderContext implements RenderContext {

    public static final class FakeFormScope implements FormScope {
        private final String name;
        public final Map<String, Object> values = new LinkedHashMap<>();
        public final Map<String, String> errors = new LinkedHashMap<>();
        public final Map<String, Object> rules = new LinkedHashMap<>();

        public FakeFormScope(String name) {
            this.name = name;
        }

        @Override public String formName() { return name; }
        @Override public Object value(String field) { return values.get(field); }
        @Override public void setValue(String field, Object value) { values.put(field, value); }
        @Override public String error(String field) { return errors.get(field); }
        @Override public void registerField(String field, Object rules) { this.rules.put(field, rules); }
    }

    public static final class FakeTheme implements Theme {
        private final boolean dark;
        public FakeTheme(boolean dark) { this.dark = dark; }
        @Override public String accent() { return "#2563EB"; }
        @Override public String foreground() { return dark ? "#F8FAFC" : "#0F172A"; }
        @Override public String muted() { return dark ? "#94A3B8" : "#64748B"; }
        @Override public String surface() { return dark ? "#131C31" : "#FFFFFF"; }
        @Override public String border() { return dark ? "#25334A" : "#E2E8F0"; }
        @Override public List<String> palette() {
            return List.of("#2563EB", "#10B981", "#F59E0B", "#8B5CF6", "#EF4444", "#06B6D4");
        }
        @Override public boolean dark() { return dark; }
    }

    private final ComponentRegistry registry;
    private final Map<String, Node> mounted = new LinkedHashMap<>();
    public final Map<String, Object> state = new LinkedHashMap<>();
    public final List<ActionRef> dispatched = new ArrayList<>();
    public final List<String> openedUrls = new ArrayList<>();
    public Predicate<String> urlPolicy;
    public boolean streaming;
    /** Which string arguments the stream ended inside, see {@link RenderContext#isTruncated}. */
    public Predicate<String> truncated = value -> false;
    public FakeFormScope formScope;
    public Theme theme = new FakeTheme(false);

    public FakeRenderContext(ComponentRegistry registry) {
        this.registry = registry;
    }

    @Override
    public Node render(UINode child) {
        if (child == null) return null;
        FxComponent comp = registry.get(child.type())
                .orElseThrow(() -> new IllegalArgumentException("Unregistered component: " + child.type()));
        String cacheKey = child.type() + "::" + child.key();
        Node existing = mounted.get(cacheKey);
        if (existing != null) {
            if (comp.update(existing, child, this)) {
                return existing;
            }
        }
        Node created = comp.create(child, this);
        mounted.put(cacheKey, created);
        return created;
    }

    @Override public boolean isStreaming() { return streaming; }
    @Override public boolean isTruncated(String value) { return value != null && truncated.test(value); }
    @Override public void dispatch(ActionRef action) { dispatched.add(action); }
    @Override public void openUrl(String url) {
        if (!streaming && allowsUrl(url)) openedUrls.add(url.trim());
    }
    @Override public boolean allowsUrl(String url) {
        if (url == null || url.isBlank()) return false;
        return urlPolicy != null ? urlPolicy.test(url.trim()) : RenderContext.super.allowsUrl(url);
    }
    @Override public Object read(Binding binding) { return state.get(binding.stateName()); }
    @Override public void write(Binding binding, Object value) { state.put(binding.stateName(), value); }
    @Override public FormScope form() { return formScope; }
    @Override public Theme theme() { return theme; }
}
