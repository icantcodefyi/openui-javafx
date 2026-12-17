package dev.openuifx.api;

/**
 * A children-slot entry that is still waiting while the answer streams: a reference to a statement that
 * has not arrived, or an inline component that cannot render until such a statement arrives.
 *
 * @param index position among the slot's rendered children before which the entry belongs
 * @param id    the referenced statement name or the inline component id, stable across frames
 * @param type  the component the entry will become when the source says so yet, otherwise null
 * @param items how many entries its first list argument has so far, such as a form's fields, otherwise 0
 */
public record PendingSlot(int index, String id, String type, int items) {}
