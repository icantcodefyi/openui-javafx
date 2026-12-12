package dev.openuifx.api;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** Maps OpenUI component names to JavaFX renderers. Hosts can override or add components. */
public final class ComponentRegistry {
    private final Map<String, FxComponent> components = new LinkedHashMap<>();

    public ComponentRegistry register(String type, FxComponent component) {
        components.put(type, component);
        return this;
    }

    public Optional<FxComponent> get(String type) {
        return Optional.ofNullable(components.get(type));
    }

    public Map<String, FxComponent> all() {
        return Map.copyOf(components);
    }
}
