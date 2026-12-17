package dev.openuifx.api;

/**
 * The fields of the enclosing {@code Form}. Input renderers register here so that validation
 * and {@code @ToAssistant} can collect their values. Outside a form, the scope still stores
 * values, and {@link #formName()} is {@code null}.
 *
 * <pre>{@code
 * FormScope form = ctx.form();
 * form.registerField("email", node.props().raw("rules"));
 * field.textProperty().addListener((o, was, now) -> form.setValue("email", now));
 * }</pre>
 */
public interface FormScope {
    /**
     * Returns the name of the enclosing form.
     *
     * @return the form name, or {@code null} outside a form
     */
    String formName();

    /**
     * Returns the current value of a field.
     *
     * @param field field name
     * @return the value, or {@code null} if none is stored
     */
    Object value(String field);

    /**
     * Tells whether a value is stored, including an explicit {@code null}.
     *
     * @param field field name
     * @return {@code true} if the field has a value
     */
    default boolean hasValue(String field) { return value(field) != null; }

    /**
     * Shows an uncommitted edit in the host snapshot until a binding arrives.
     *
     * @param field field name
     * @param value the edited value
     */
    default void previewValue(String field, Object value) {}

    /**
     * Stores a user edit.
     *
     * @param field field name
     * @param value JSON-compatible value
     */
    void setValue(String field, Object value);

    /**
     * Returns the validation message from the last check of a field: a submit attempt, or
     * {@link #validateField(String)} when the field lost focus or a choice was committed.
     *
     * @param field field name
     * @return the message, or {@code null} if the field is valid or was not checked
     */
    String error(String field);

    /**
     * Checks one field against its registered rules now and shows or clears its message, as
     * react-ui does when an {@code Input} loses focus or a {@code Select} value is committed.
     * Outside a form, and for a field without rules, this does nothing.
     *
     * @param field field name
     */
    default void validateField(String field) {}

    /**
     * Hides a field's validation message until the next check, as when the user focuses it.
     *
     * @param field field name
     */
    default void clearError(String field) {}

    /**
     * Registers a field and its validation rules for this frame.
     *
     * @param field field name
     * @param rules the evaluated rules object or list, or {@code null}
     */
    void registerField(String field, Object rules);
}
