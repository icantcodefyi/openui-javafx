package dev.openuifx.api;

import java.util.Map;

@FunctionalInterface
public interface AssistantListener {
    /** Called on the FX thread. Context is an arbitrary JSON value, possibly null. */
    void onMessage(String message, Object context, Map<String, Object> formState);
}
