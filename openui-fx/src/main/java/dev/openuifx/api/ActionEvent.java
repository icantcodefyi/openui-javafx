package dev.openuifx.api;

import java.util.Map;

/** Host event with the state snapshot at this particular step of an action sequence. */
public record ActionEvent(String type, String humanFriendlyMessage, Map<String, Object> params,
                          String formName, Map<String, Object> formState) {}
