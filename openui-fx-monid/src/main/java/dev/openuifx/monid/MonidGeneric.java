package dev.openuifx.monid;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Turns the replies of {@code /v1/discover}, {@code /v1/inspect}, {@code /v1/run} and
 * {@code /v1/wallet/balance} into flat maps that OpenUI Lang can pluck columns from.
 */
final class MonidGeneric {
    static final int MAX_ROWS = 200;
    private static final int MAX_TEXT = 400;
    /** Keys that usually hold the list of results, checked in this order. */
    private static final List<String> LIST_KEYS = List.of(
            "rows", "results", "items", "data", "records", "reviews", "places", "posts", "videos",
            "comments", "products", "jobs", "organic_results", "local_results");
    private static final Set<String> DOWN = Set.of("outage", "down", "offline", "disabled", "unavailable");
    /** Words in an endpoint path that mean it changes something: sends, writes, buys or deletes. */
    private static final Set<String> WRITE_WORDS = Set.of(
            "send", "delete", "remove", "purchase", "buy", "checkout", "pay", "charge", "refund", "transfer",
            "publish", "create", "update", "write", "put", "cancel", "reply", "upload", "mint", "tweet",
            "subscribe", "unsubscribe", "invite", "edit", "modify", "save", "submit");
    /** Category or side-effect labels that mean the same. "post" counts here, but not in a path, where it is usually a noun. */
    private static final Set<String> WRITE_LABELS = Set.of(
            "send", "post", "purchase", "delete", "write", "payment", "payments", "side-effect", "side-effects", "mutating");

    private MonidGeneric() {}

    /**
     * Discover results as rows. Drops endpoints marked down or not read-only, and endpoints whose
     * cheapest call costs more than {@code maxCost}; {@code hidden} counts them.
     */
    static Map<String, Object> discover(Map<String, Object> reply, String query, double maxCost, boolean allowSideEffects) {
        List<Map<String, Object>> rows = new ArrayList<>();
        int hidden = 0;
        for (Object entry : list(reply.get("results"))) {
            Map<String, Object> r = map(entry);
            Map<String, Object> metrics = map(r.get("metrics"));
            String status = text(metrics.get("status")).toLowerCase(Locale.ROOT);
            Object price = r.get("price");
            if (DOWN.contains(status) || (!allowSideEffects && sideEffect(r) != null) || MonidPricing.cheapestUsd(price) > maxCost) {
                hidden++;
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("provider", text(r.get("provider")));
            row.put("providerName", text(r.get("providerName")));
            row.put("endpoint", text(r.get("endpoint")));
            row.put("description", text(r.get("description")));
            row.put("price", MonidPricing.label(price));
            row.put("priceUsd", MonidPricing.baseUsd(price));
            row.put("priceType", text(map(price).get("type")));
            row.put("status", status.isEmpty() ? "unknown" : status);
            Long p50 = p50(metrics);
            if (p50 != null) row.put("p50Ms", p50);
            if (r.get("score") instanceof Number n) row.put("score", n.doubleValue());
            rows.add(Collections.unmodifiableMap(row));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("query", query);
        result.put("count", rows.size());
        result.put("hidden", hidden);
        result.put("rows", Collections.unmodifiableList(rows));
        return Collections.unmodifiableMap(result);
    }

    /** The endpoint's input fields as rows, its price, and the raw input schema. */
    static Map<String, Object> inspect(Map<String, Object> reply) {
        List<Map<String, Object>> fields = new ArrayList<>();
        Map<String, Object> input = map(reply.get("input"));
        for (String location : List.of("body", "queryParams", "pathParams", "query", "path")) {
            Map<String, Object> schema = map(input.get(location));
            Set<Object> required = new java.util.HashSet<>(list(schema.get("required")));
            for (var entry : map(schema.get("properties")).entrySet()) {
                Map<String, Object> p = map(entry.getValue());
                Map<String, Object> field = new LinkedHashMap<>();
                field.put("name", entry.getKey());
                field.put("in", location.startsWith("query") ? "queryParams" : location.startsWith("path") ? "pathParams" : "body");
                field.put("type", type(p));
                field.put("required", required.contains(entry.getKey()));
                field.put("description", text(p.get("description")));
                List<Object> options = list(p.get("enum"));
                if (options.isEmpty() && map(p.get("items")).get("enum") instanceof List<?> l) options = new ArrayList<>(l);
                if (!options.isEmpty()) field.put("options", options);
                if (p.containsKey("default")) field.put("default", p.get("default"));
                if (p.get("minimum") instanceof Number n) field.put("minimum", n.doubleValue());
                if (p.get("maximum") instanceof Number n) field.put("maximum", n.doubleValue());
                fields.add(Collections.unmodifiableMap(field));
            }
        }
        Object price = reply.get("price");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("provider", text(reply.get("provider")));
        result.put("endpoint", text(reply.get("endpoint")));
        result.put("description", text(reply.get("description")));
        result.put("summary", text(reply.get("summary")));
        result.put("price", MonidPricing.label(price));
        result.put("priceUsd", MonidPricing.baseUsd(price));
        result.put("priceType", text(map(price).get("type")));
        result.put("priceNotes", String.join(" ", list(map(price).get("notes")).stream().map(String::valueOf).toList()));
        result.put("docUrl", text(reply.get("docUrl")));
        result.put("method", text(reply.get("method")));
        String effect = sideEffect(reply);
        result.put("readOnly", effect == null);
        result.put("sideEffect", effect == null ? "" : effect);
        Long p50 = p50(map(reply.get("metrics")));
        if (p50 != null) result.put("p50Ms", p50);
        result.put("count", fields.size());
        result.put("fields", Collections.unmodifiableList(fields));
        result.put("rows", Collections.unmodifiableList(fields));
        result.put("rawPrice", price == null ? Map.of() : price);
        result.put("inputSchema", input);
        return Collections.unmodifiableMap(result);
    }

    /** The defaults the schema gives for query and body fields, used to bound per-result prices. A body default wins. */
    static Map<String, Object> defaults(Map<String, Object> inspection) {
        Map<String, Object> defaults = new LinkedHashMap<>();
        for (String location : List.of("queryParams", "body")) {
            for (Object f : list(inspection.get("fields"))) {
                Map<String, Object> field = map(f);
                if (location.equals(field.get("in")) && field.containsKey("default")) defaults.put(text(field.get("name")), field.get("default"));
            }
        }
        return defaults;
    }

    /**
     * The fields a price depends on, from a run input shaped as {@code body}, {@code queryParams}
     * and {@code pathParams}: the query parameters, then the body, which wins on a clash.
     */
    static Map<String, Object> priced(Map<String, Object> input) {
        Map<String, Object> fields = new LinkedHashMap<>(map(input.get("queryParams")));
        fields.putAll(map(input.get("body")));
        return fields;
    }

    /**
     * Why an endpoint may change something rather than only read, or {@code null} when nothing says
     * so. Monid's replies carry no read-only flag today, so this reads every sign there is: a
     * {@code readOnly: false} or {@code sideEffects} field if one appears, a {@code DELETE},
     * {@code PUT} or {@code PATCH} method, a category or tag such as {@code payments}, and a verb
     * such as {@code send} or {@code create} in the endpoint path.
     */
    static String sideEffect(Map<String, Object> entry) {
        Object readonly = entry.containsKey("readonly") ? entry.get("readonly") : entry.get("readOnly");
        if (Boolean.FALSE.equals(readonly) || "false".equals(readonly)) return "marked not read-only";
        Object effects = entry.containsKey("sideEffects") ? entry.get("sideEffects") : entry.get("side_effects");
        if (Boolean.TRUE.equals(effects)) return "marked with side effects";
        if (effects instanceof List<?> l && !l.isEmpty()) return "side effects: " + String.join(", ", l.stream().map(String::valueOf).toList());
        if (effects instanceof String s && !s.isBlank() && !s.equalsIgnoreCase("none") && !s.equalsIgnoreCase("false")) return "side effects: " + s;
        String method = text(entry.get("method")).toUpperCase(Locale.ROOT);
        if (Set.of("DELETE", "PUT", "PATCH").contains(method)) return "method " + method;
        for (String key : List.of("categories", "tags", "category")) {
            Object value = entry.get(key);
            for (Object label : value instanceof List<?> l ? l : value == null ? List.of() : List.of(value)) {
                String word = text(label).toLowerCase(Locale.ROOT);
                if (WRITE_LABELS.contains(word)) return key.startsWith("tag") ? "tagged " + word : "category " + word;
            }
        }
        for (String word : text(entry.get("endpoint")).toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
            if (WRITE_WORDS.contains(word)) return "the endpoint says " + word;
        }
        return null;
    }

    /** A completed run: the list in its output as flat rows, or the object as {@code item}. */
    static Map<String, Object> run(Map<String, Object> envelope, MonidReceipt receipt) {
        Object output = envelope.get("output");
        List<Object> items = itemsOf(output);
        List<Map<String, Object>> rows = new ArrayList<>();
        if (items != null) {
            for (Object item : items) {
                if (rows.size() == MAX_ROWS) break;
                rows.add(Collections.unmodifiableMap(flatten(item)));
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("provider", receipt.provider());
        result.put("endpoint", receipt.endpoint());
        result.put("status", receipt.status());
        result.put("runId", receipt.runId());
        result.put("count", rows.size());
        result.put("rows", Collections.unmodifiableList(rows));
        if (items == null && output instanceof Map<?, ?>) result.put("item", Collections.unmodifiableMap(flatten(output)));
        result.put("output", output);
        result.put("costUsd", receipt.costUsd());
        result.put("cost", receipt.costText());
        result.put("receipt", receipt.toMap());
        return Collections.unmodifiableMap(result);
    }

    /** The same result with another receipt, for a cache hit. */
    static Map<String, Object> withReceipt(Map<String, Object> result, MonidReceipt receipt) {
        Map<String, Object> copy = new LinkedHashMap<>(result);
        copy.put("costUsd", receipt.costUsd());
        copy.put("cost", receipt.costText());
        copy.put("receipt", receipt.toMap());
        return Collections.unmodifiableMap(copy);
    }

    static Map<String, Object> wallet(Map<String, Object> reply) {
        Map<String, Object> balance = map(reply.get("balance"));
        Map<String, Object> held = map(reply.get("held"));
        double value = balance.get("value") instanceof Number n ? n.doubleValue() : 0;
        double heldValue = held.get("value") instanceof Number n ? n.doubleValue() : 0;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("balance", value);
        result.put("held", heldValue);
        result.put("available", value - heldValue);
        result.put("currency", text(balance.getOrDefault("currency", "USD")));
        result.put("text", MonidPricing.money(value));
        return Collections.unmodifiableMap(result);
    }

    /**
     * What Monid billed for a run, in USD, from its own billing record: {@code billing.actualCost},
     * then {@code billing.reportedCost}, then {@code cost}, then {@code billing.calculatedCost}.
     */
    static double billedUsd(Map<String, Object> envelope) {
        Map<String, Object> billing = map(envelope.get("billing"));
        for (Object amount : new Object[]{billing.get("actualCost"), billing.get("reportedCost"),
                envelope.get("cost"), billing.get("calculatedCost")}) {
            Double usd = usd(amount);
            if (usd != null) return usd;
        }
        return 0;
    }

    private static Double usd(Object amount) {
        if (amount instanceof Number n) return n.doubleValue();
        Map<String, Object> a = map(amount);
        if (!(a.get("value") instanceof Number n)) return null;
        String unit = text(a.get("unit")).toUpperCase(Locale.ROOT);
        return switch (unit) {
            case "MICRO_DOLLAR", "MICRO_DOLLARS", "MICRO_USD" -> n.doubleValue() / 1_000_000;
            case "CENT", "CENTS" -> n.doubleValue() / 100;
            default -> n.doubleValue();
        };
    }

    private static List<Object> itemsOf(Object output) {
        if (output instanceof List<?> l) return new ArrayList<>(l);
        if (!(output instanceof Map<?, ?> m)) return null;
        for (String key : LIST_KEYS) {
            if (m.get(key) instanceof List<?> l && (l.isEmpty() || l.get(0) instanceof Map<?, ?>)) return new ArrayList<>(l);
        }
        for (Object value : m.values()) {
            if (value instanceof List<?> l && !l.isEmpty() && l.get(0) instanceof Map<?, ?>) return new ArrayList<>(l);
        }
        return null;
    }

    /** One level of nesting becomes {@code parent_child} keys; anything deeper becomes JSON text. */
    static Map<String, Object> flatten(Object item) {
        Map<String, Object> row = new LinkedHashMap<>();
        if (!(item instanceof Map<?, ?> m)) {
            row.put("value", item);
            return row;
        }
        for (var entry : m.entrySet()) {
            String key = String.valueOf(entry.getKey());
            Object value = entry.getValue();
            if (value instanceof Map<?, ?> inner) {
                for (var e : inner.entrySet()) row.put(key + "_" + e.getKey(), cell(e.getValue()));
            } else {
                row.put(key, cell(value));
            }
        }
        return row;
    }

    private static Object cell(Object value) {
        if (value == null || value instanceof Number || value instanceof Boolean) return value;
        if (value instanceof String s) return s.length() > MAX_TEXT ? s.substring(0, MAX_TEXT - 1) + "…" : s;
        if (value instanceof List<?> l && l.stream().allMatch(v -> v == null || v instanceof String || v instanceof Number || v instanceof Boolean)) {
            return String.join(", ", l.stream().map(String::valueOf).toList());
        }
        if (value instanceof Map<?, ?> m && m.values().stream().allMatch(v -> v instanceof String || v instanceof Number)) {
            List<String> parts = new ArrayList<>();
            m.forEach((k, v) -> parts.add(k + ": " + v));
            return String.join(", ", parts);
        }
        String json = MonidJson.encode(value);
        return json.length() > MAX_TEXT ? json.substring(0, MAX_TEXT - 1) + "…" : json;
    }

    private static Long p50(Map<String, Object> metrics) {
        return map(metrics.get("runTimeMs")).get("p50") instanceof Number n ? n.longValue() : null;
    }

    private static String type(Map<String, Object> p) {
        Object t = p.get("type");
        if (t instanceof List<?> l) t = l.stream().map(String::valueOf).filter(v -> !"null".equals(v)).findFirst().orElse("string");
        String type = t == null ? "string" : String.valueOf(t);
        if ("array".equals(type)) return "array:" + type(map(p.get("items")));
        return type;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> map(Object value) {
        return value instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }

    @SuppressWarnings("unchecked")
    static List<Object> list(Object value) {
        return value instanceof List<?> l ? (List<Object>) l : List.of();
    }

    static String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
