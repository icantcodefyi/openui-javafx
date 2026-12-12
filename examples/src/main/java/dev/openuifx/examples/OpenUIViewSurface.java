package dev.openuifx.examples;

import javafx.scene.layout.Region;

import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Consumer;

/**
 * Compile-guard adapter matching the {@code OpenUIView} API specified in CONTRACT.md
 * ({@code push(delta)}, {@code finish()}, {@code reset()}, {@code setAssistantListener},
 * {@code setToolProvider}).
 *
 * <p><b>Swap note:</b> Once the parallel CORE agent's {@code dev.openuifx.OpenUIView} merges into
 * {@code openui-fx}, replace {@link EmbeddedOpenUIView} in {@link Playground} with a thin
 * delegation to {@code dev.openuifx.OpenUIView} (one-line swap).
 */
public interface OpenUIViewSurface {

    Region asNode();

    /** Feed an incremental OpenUI Lang token/chunk delta while streaming. */
    void push(String delta);

    /** Signal end of stream so interactive controls transition out of pending state. */
    void finish();

    /** Reset parser, runtime state, and mounted JavaFX nodes for a new response. */
    void reset();

    /** Register a callback invoked when the user triggers a {@code @ToAssistant} action. */
    void setAssistantListener(Consumer<AssistantEvent> listener);

    /** Register a host tool provider for {@code Query}/{@code Mutation} calls. */
    void setToolProvider(BiFunction<String, Map<String, Object>, Object> toolProvider);

    /** Switch between light and dark themes. */
    void setDarkMode(boolean dark);

    /** Optional listener for diagnostic action events (shown in the Playground event bar). */
    default void setEventLogListener(Consumer<String> logListener) {}

    record AssistantEvent(String message, Map<String, Object> formValues) {}
}
