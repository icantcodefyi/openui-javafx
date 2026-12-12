package dev.openuifx.examples;

import dev.openuifx.api.ToolProvider;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** A session-local notebook for replay sheets. Never attached to model-generated views. */
final class DemoTools implements ToolProvider {
    private final Map<String, String> notes = new HashMap<>();

    @Override public CompletableFuture<?> call(String tool, Map<String, Object> args) {
        String sheet = String.valueOf(args.get("sheet"));
        return switch (tool) {
            case "save" -> {
                notes.put(sheet, String.valueOf(args.get("value")));
                yield CompletableFuture.completedFuture(true);
            }
            case "read" -> CompletableFuture.completedFuture(notes.containsKey(sheet)
                    ? "Saved locally · " + notes.get(sheet) : "No entry saved in this session");
            default -> null;
        };
    }
}
