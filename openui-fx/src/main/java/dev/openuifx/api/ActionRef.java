package dev.openuifx.api;

/**
 * Handle to an evaluated action, such as {@code @ToAssistant("Book it")}, {@code @Set(...)}
 * or {@code Action([...])}. Renderers receive it from {@link Props#action(String)} and run
 * it with {@link RenderContext#dispatch(ActionRef)}.
 *
 * <pre>{@code
 * ActionRef action = node.props().action("action");
 * button.setOnAction(e -> { if (action != null) ctx.dispatch(action); });
 * }</pre>
 */
public interface ActionRef {
    /**
     * Returns a short summary for debugging.
     *
     * @return text such as {@code ToAssistant("Book it")}
     */
    String describe();
}
