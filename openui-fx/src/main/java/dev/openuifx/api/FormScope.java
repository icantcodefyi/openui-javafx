package dev.openuifx.api;

/** Field registry of the enclosing Form. Inputs register so validation and @ToAssistant can collect values. */
public interface FormScope {
    String formName();
    /** Current value of a named field (or null). */
    Object value(String field);
    /** Whether a value is stored, including an explicit null. */
    default boolean hasValue(String field) { return value(field) != null; }
    /** Show an uncommitted field edit in the host snapshot until a binding arrives. */
    default void previewValue(String field, Object value) {}
    void setValue(String field, Object value);
    /** Validation error message for the field after the last submit attempt, or null. */
    String error(String field);
    /** Register rules (the evaluated rules object, may be null) for a field. */
    void registerField(String field, Object rules);
}
