package dev.openuifx.api;

import java.util.Map;

/**
 * An action step that leaves the view: {@code @ToAssistant}, {@code @OpenUrl} or a custom
 * action. Action listeners receive every such event, with the form state at that step.
 * State steps such as {@code @Set} stay inside the view.
 *
 * <pre>{@code
 * view.addActionListener(event -> log.info(event.type() + " " + event.params()));
 * }</pre>
 *
 * @param type                 step type, such as {@code "continue_conversation"} for
 *                             {@code @ToAssistant}, {@code "open_url"} for {@code @OpenUrl},
 *                             or the name of a custom action
 * @param humanFriendlyMessage text for the assistant, or the label of the control
 * @param params               step arguments, such as {@code url} or {@code context}
 * @param formName             name of the enclosing form, or {@code null}
 * @param formState            values of the enclosing form when the step ran
 */
public record ActionEvent(String type, String humanFriendlyMessage, Map<String, Object> params,
                          String formName, Map<String, Object> formState) {}
