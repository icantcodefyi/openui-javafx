package dev.openuifx.api;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Maps OpenUI component names to the renderers that draw them. Start from
 * {@code StandardComponents.createRegistry()} in {@code openui-fx-components}, then replace
 * or add renderers before you create the view.
 *
 * <pre>{@code
 * ComponentRegistry registry = StandardComponents.createRegistry()
 *         .register("Rating", new RatingComponent());
 * OpenUIView view = new OpenUIView(spec.library(), registry);
 * }</pre>
 */
public final class ComponentRegistry {
    private final Map<String, FxComponent> components = new LinkedHashMap<>();

    /** Creates an empty registry. Every component then renders as an "unsupported" notice. */
    public ComponentRegistry() {}

    /**
     * Registers a renderer, replacing any earlier one for the same name.
     *
     * @param type      component name from the library, such as {@code "Card"}
     * @param component the renderer
     * @return this registry, for chaining
     */
    public ComponentRegistry register(String type, FxComponent component) {
        Objects.requireNonNull(type, "type is null. Pass the component name from the library, such as \"Card\".");
        Objects.requireNonNull(component, () -> "component for \"" + type + "\" is null.");
        components.put(type, component);
        return this;
    }

    /**
     * Looks up a renderer.
     *
     * @param type component name
     * @return the renderer, or empty if none is registered
     */
    public Optional<FxComponent> get(String type) {
        return Optional.ofNullable(components.get(type));
    }

    /**
     * Returns every registration.
     *
     * @return an immutable copy, keyed by component name
     */
    public Map<String, FxComponent> all() {
        return Map.copyOf(components);
    }
}
