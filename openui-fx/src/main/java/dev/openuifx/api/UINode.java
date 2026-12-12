package dev.openuifx.api;

/**
 * One evaluated component instance, as handed to a renderer.
 *
 * @param type  component name, e.g. "Card"
 * @param key   stable identity across streaming updates (statement id + path); the reconciler
 *              reuses the existing JavaFX node when type and key match
 * @param props evaluated props, in the library's positional order
 */
public record UINode(String type, String key, Props props) {}
