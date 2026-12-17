package dev.openuifx.api;

import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Serves {@code Query(...)} and {@code Mutation(...)} statements. The view calls it on the
 * JavaFX application thread.
 *
 * <pre>{@code
 * view.setToolProvider((tool, args) -> switch (tool) {
 *     case "tickets" -> CompletableFuture.supplyAsync(() -> Map.of("count", 7));
 *     default -> null;
 * });
 * }</pre>
 */
@FunctionalInterface
public interface ToolProvider {
    /**
     * Starts a tool call. Return promptly and do the work elsewhere.
     *
     * @param tool the tool name from the statement
     * @param args the evaluated arguments
     * @return a future that completes on any thread with JSON-compatible data, or {@code null}
     *         if this provider does not know the tool
     */
    CompletableFuture<?> call(String tool, Map<String, Object> args);
}
