package dev.openuifx.api;

/**
 * A {@code $variable} passed where a component accepts a two-way binding, such as
 * {@code Input("city", value: $city)}. Read and write it through the render context.
 *
 * <pre>{@code
 * Binding binding = node.props().binding("value");
 * Object current = ctx.read(binding);
 * ctx.write(binding, "Paris");
 * }</pre>
 *
 * @param stateName the variable name including the {@code $}, such as {@code "$city"}
 */
public record Binding(String stateName) {}
