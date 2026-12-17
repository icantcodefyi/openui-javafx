package dev.openuifx.adapter;

import com.openui.lang.*;
import dev.openuifx.api.Binding;
import dev.openuifx.api.FormScope;
import dev.openuifx.api.UINode;

import java.util.*;
import static dev.openuifx.adapter.Values.*;

/** One form instance. Values live in the session store, registrations last one render. */
final class Fields implements FormScope {
    private static List<ParsedRule> rules(Object input) {
        return input instanceof List<?> ? dev.openuifx.ValidationRules.parse(input)
                : RuleValidationKt.parseStructuredRules(of(input));
    }

    private record Field(String type, Binding binding, List<ParsedRule> rules) {}
    private final String name;
    private final Session session;
    private final Map<String, Field> registered = new LinkedHashMap<>();
    private final Map<String, OpenUIValue> provisional = new HashMap<>();
    private final Map<String, String> errors = new HashMap<>();

    Fields(String name, Session session) {
        this.name = name;
        this.session = session;
    }

    void begin() {
        registered.clear();
        // Every reconciliation begins here, so this is where the rendering session is published.
        PendingSlots.frame(session);
    }
    public String formName() { return name; }
    public String error(String field) { return errors.get(field); }

    private OpenUIObject values() {
        if (name == null) return session.store.getSnapshot();
        return session.store.get(name) instanceof OpenUIObject o ? o : EMPTY;
    }

    OpenUIValue current(String field) {
        var registration = registered.get(field);
        if (registration != null && registration.binding != null)
            return session.store.get(registration.binding.stateName());
        var entry = values().get(field);
        return entry instanceof OpenUIObject o ? o.get("value") : entry;
    }

    public boolean hasValue(String field) { return current(field) != null; }
    public Object value(String field) { return unwrap(current(field)); }

    void clear(String field) {
        if (errors.remove(field) != null) session.changed();
    }

    public void setValue(String field, Object value) {
        var registration = registered.get(field);
        clear(field);
        if (registration != null && registration.binding != null) {
            // An edit made before the binding arrived was stored under the form name.
            // The user can keep typing while the binding name is still incomplete.
            var prior = provisional.remove(field);
            if (prior != null && prior.equals(values().get(field))) {
                var fields = new LinkedHashMap<>(map(values()));
                fields.remove(field);
                session.write(name, of(fields), false);
            }
            session.write(registration.binding.stateName(), of(value), false);
            return;
        }
        var wrapped = of(Map.of("value", of(value)));
        if (name == null) {
            session.write(field, wrapped, false);
            // A standalone field is stored as {value: ...}. Its value is the part the user wrote,
            // so a host update issued before this edit does not replace it (see StreamingEdits.hostUpdate).
            session.edits.userWrite(field, "value");
        } else {
            var fields = new LinkedHashMap<String, Object>(map(values()));
            if (session.streaming()) provisional.put(field, wrapped);
            else provisional.remove(field);
            fields.put(field, wrapped);
            session.write(name, of(fields), false);
            session.edits.userWrite(name, field);
        }
    }

    void track(UINode node) {
        var props = node.props();
        String field = props.string("name");
        if (field != null && !node.type().equals("Form")) {
            registered.put(field, new Field(node.type().toLowerCase(Locale.ROOT), props.binding("value"),
                    rules(props.raw("rules"))));
        }
    }

    public void registerField(String field, Object rules) {
        var prior = registered.getOrDefault(field, new Field("input", null, List.of()));
        registered.put(field, new Field(prior.type, prior.binding, rules(rules)));
    }

    boolean validate() {
        if (!errors.isEmpty()) session.changed();
        errors.clear();
        if (name == null) return true;
        registered.forEach((key, field) -> {
            var value = Objects.requireNonNullElse(current(key), NIL);
            var error = field.type.equals("slider") ? sliderError(value, field.rules)
                    : RuleValidationKt.validateRules(value, field.rules);
            if (error != null) errors.put(key, error);
        });
        return errors.isEmpty();
    }

    /**
     * Rules are written for one number, so react-ui 0.20.5 checks each number of a slider value
     * and reports the first that fails. An empty value is checked as a missing one.
     */
    static String sliderError(OpenUIValue value, List<ParsedRule> rules) {
        if (!(value instanceof OpenUIArray array)) return RuleValidationKt.validateRules(value, rules);
        if (array.getItems().isEmpty()) return RuleValidationKt.validateRules(NIL, rules);
        for (OpenUIValue item : array.getItems()) {
            var error = RuleValidationKt.validateRules(item, rules);
            if (error != null) return error;
        }
        return null;
    }

    Map<String, Object> payload() {
        // Submission metadata belongs to the field registration, not the saved value.
        var data = new LinkedHashMap<>(name == null ? session.pageState() : map(values()));
        registered.forEach((field, registration) -> {
            if (registration.binding == null && data.get(field) instanceof Map<?, ?> entry
                    && entry.containsKey("value") && !entry.containsKey("componentType")) {
                var item = new LinkedHashMap<Object, Object>(entry);
                item.put("componentType", registration.type);
                data.put(field, Collections.unmodifiableMap(item));
            } else if (name != null && registration.binding != null) {
                var item = new LinkedHashMap<String, Object>();
                item.put("value", value(field));
                item.put("componentType", registration.type);
                data.put(field, Collections.unmodifiableMap(item));
            }
        });
        return name == null ? Collections.unmodifiableMap(data) : Map.of(name, Collections.unmodifiableMap(data));
    }
}
