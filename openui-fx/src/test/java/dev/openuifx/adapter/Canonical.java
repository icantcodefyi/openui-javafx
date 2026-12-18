package dev.openuifx.adapter;

import com.openui.lang.*;
import kotlin.Unit;

import java.util.*;
import java.util.stream.Collectors;

import static dev.openuifx.adapter.Fixtures.*;

/** The language fixture wire format. Only null element props are omitted, never null array items. */
final class Canonical {
    final ParseResult result;
    final EvaluationContext context;
    final List<Map<String, Object>> errors = new ArrayList<>();
    final OpenUIElement tree;
    final Object root;

    Canonical(ParseResult result) {
        this.result = result;
        result.getMeta().getErrors().forEach(this::error);
        Store store = new Store();
        store.initialize(result.getStateDeclarations(), Values.EMPTY);
        context = new EvaluationContext(store.getSnapshot(), Map.of(), Map.of(), e -> {
            error(e);
            return Unit.INSTANCE;
        }, null);
        tree = result.evaluateRoot(context);
        root = summarize(tree);
    }

    private void error(OpenUIError error) { errors.add(fields(error)); }

    /** The structural fields of an error object (language.md §8.3) that fixtures compare. */
    static Map<String, Object> fields(OpenUIError error) {
        var fields = new HashMap<String, Object>();
        fields.put("source", error.getSource().getWire());
        fields.put("code", error.getCode().getWire());
        fields.put("statementId", error.getStatementId());
        fields.put("component", error.getComponent());
        fields.put("path", error.getPath());
        return fields;
    }

    Object summarize(OpenUIValue value) {
        if (value instanceof OpenUIElement e) {
            Map<String, Object> props = dict(summarize(e.getProps()));
            props.values().removeIf(Objects::isNull);
            return Map.of("type", e.getTypeName(), "props", props);
        }
        if (value instanceof OpenUIActionPlanValue plan)
            return Map.of("actions", plan.getSteps().stream().map(this::step).toList());
        if (value instanceof ReactiveAssign a) return Map.of("$binding", a.getTarget());
        if (value instanceof OpenUIArray a) return a.getItems().stream().map(this::summarize).toList();
        if (value instanceof OpenUIObject o) {
            var fields = new LinkedHashMap<String, Object>();
            o.getKeys().forEach(k -> fields.put(k, summarize(o.get(k))));
            return fields;
        }
        return Values.unwrap(value);
    }

    private Object step(ActionStep step) {
        if (step instanceof ActionStep.ContinueConversation s) {
            Object context = summarize(s.getContext());
            return Map.of("action", "ToAssistant", "args", context == null
                    ? List.of(s.getMessage()) : List.of(s.getMessage(), context));
        }
        if (step instanceof ActionStep.OpenUrl s) return Map.of("action", "OpenUrl", "args", List.of(s.getUrl()));
        if (step instanceof ActionStep.SetState s) return Map.of("action", "Set", "args",
                Arrays.asList(s.getTarget(), summarize(result.evaluate(s.getValueAst(), context))));
        if (step instanceof ActionStep.Reset s) return Map.of("action", "Reset", "args", s.getTargets());
        if (step instanceof ActionStep.Run s) return Map.of("action", "Run", "args", List.of(s.getStatementId()));
        if (step instanceof ActionStep.Custom s) {
            var schema = dict(dict(json(ROOT, "library.json")).get("schema"));
            var action = dict(dict(schema.get("actions")).get(s.getName()));
            var keys = dict(dict(action.get("params")).get("properties")).keySet();
            return Map.of("action", s.getName(), "args", keys.stream().map(k -> summarize(s.getParams().get(k))).toList());
        }
        throw new AssertionError(step);
    }

    String serialize() {
        var named = new LinkedHashMap<String, String>();
        String rootText = component(tree, named);
        return "root = " + rootText + "\n" + String.join("\n", named.values());
    }

    private String component(OpenUIElement e, Map<String, String> named) {
        var args = new ArrayList<String>();
        int keep = 0;
        for (var param : LIBRARY.componentParams(e.getTypeName())) {
            var v = e.getProps().get(param.getName());
            args.add(expression(v, named));
            if (param.getRequired() || (v != null && !v.isNull())) keep = args.size();
        }
        return e.getTypeName() + "(" + String.join(", ", args.subList(0, keep)) + ")";
    }

    private String expression(OpenUIValue value, Map<String, String> named) {
        if (value instanceof OpenUIElement e) {
            String code = component(e, named);
            String id = e.getStatementId();
            if (id == null) return code;
            named.put(id, id + " = " + code);
            return id;
        }
        if (value instanceof OpenUIArray a) return a.getItems().stream().map(v -> expression(v, named))
                .collect(Collectors.joining(", ", "[", "]"));
        if (value instanceof OpenUIObject o) return o.getKeys().stream().map(k -> k + ": " + expression(o.get(k), named))
                .collect(Collectors.joining(", ", "{", "}"));
        return value == null ? "null" : value.toJson();
    }
}
