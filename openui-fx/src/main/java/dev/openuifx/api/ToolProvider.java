package dev.openuifx.api;

import java.util.Map;
import java.util.concurrent.CompletableFuture;

@FunctionalInterface
public interface ToolProvider {
    /** Return promptly. Complete with JSON-compatible data on any thread, or return null for a missing tool. */
    CompletableFuture<?> call(String tool, Map<String, Object> args);
}
