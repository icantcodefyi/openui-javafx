package dev.openuifx.api;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * Serves {@code Query(...)} and {@code Mutation(...)} statements. The view calls it on the
 * JavaFX application thread.
 *
 * <pre>{@code
 * view.setToolProvider(ToolProvider.of(Map.of(
 *         "tickets", args -> CompletableFuture.supplyAsync(() -> Map.of("count", 7)))));
 * }</pre>
 *
 * <p>Every number in {@code args} is a {@link Double}, as the language has one number type, so
 * {@code Query("getUser", {id: $id})} with {@code $id = 1} passes {@code id=1.0}. Read an id or
 * a count with {@link dev.openuifx.OpenUIValues#asLong(Object)} or
 * {@link dev.openuifx.OpenUIValues#asInt(Object)}, and text with
 * {@link dev.openuifx.OpenUIValues#asString(Object)}:
 *
 * <pre>{@code
 * view.setToolProvider(ToolProvider.of(Map.of("getUser", args -> CompletableFuture.supplyAsync(() -> {
 *     long id = OpenUIValues.asLong(args.get("id"));                   // 1, not 1.0
 *     return Map.of("id", id, "key", "user" + OpenUIValues.asString(args.get("id")));   // "user1"
 * }))));
 * }</pre>
 *
 * A call to a tool the provider does not know reports {@code tool-not-found}, with a hint that
 * lists {@link #toolNames()}.
 */
@FunctionalInterface
public interface ToolProvider {
    /**
     * Starts a tool call. Return promptly and do the work elsewhere.
     *
     * @param tool the tool name from the statement
     * @param args the evaluated arguments, as JSON-compatible data with numbers as {@code Double}
     * @return a future that completes on any thread with JSON-compatible data, or {@code null}
     *         if this provider does not know the tool
     */
    CompletableFuture<?> call(String tool, Map<String, Object> args);

    /**
     * Names the tools this provider serves, for the {@code tool-not-found} hint (§6.4).
     *
     * @return the tool names in display order; empty by default
     */
    default Set<String> toolNames() { return Set.of(); }

    /**
     * Serves tools from a map of handlers keyed by case-sensitive tool name. A name that is not
     * in the map is reported as {@code tool-not-found}, with the map's keys as the available tools.
     *
     * @param tools handlers keyed by tool name; each returns a future for its result
     * @return a provider that lists the map's keys in its iteration order
     */
    static ToolProvider of(Map<String, ? extends Function<Map<String, Object>, ? extends CompletableFuture<?>>> tools) {
        var handlers = Collections.unmodifiableMap(new LinkedHashMap<>(tools));
        return new ToolProvider() {
            @Override public CompletableFuture<?> call(String tool, Map<String, Object> args) {
                var handler = handlers.get(tool);
                if (handler == null) return null;
                CompletableFuture<?> result = handler.apply(args);
                return result == null ? CompletableFuture.completedFuture(null) : result;
            }

            @Override public Set<String> toolNames() { return handlers.keySet(); }
        };
    }
}
