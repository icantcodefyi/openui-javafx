package dev.openuifx.api;

/** Opaque handle to an evaluated action plan (@ToAssistant, @Set, @Run, Action([...]) ...). Run it via RenderContext.dispatch. */
public interface ActionRef {
    /** Human-readable summary for debugging, e.g. "ToAssistant(\"Book it\")". */
    String describe();
}
