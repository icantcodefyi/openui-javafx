package dev.openuifx.adapter;

import com.openui.lang.*;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What one evaluation found unfinished: strings cut off by the end of the text, action plans
 * that error recovery changed, and elements whose action was dropped. Each render makes a new
 * one for the values it evaluated, and those values carry it to components (see
 * {@link Values.Properties}), so a verdict is never looked up for a value from another frame.
 */
final class Safety {
    static final Safety NONE = new Safety();

    // The converter hands the exact evaluated String to components. Equal text in a
    // different property must never inherit an unfinished literal's status.
    private final Set<String> truncated = identitySet();
    private final Set<OpenUIActionPlanValue> unsafe = identitySet();
    private final Set<OpenUIElement> missing = identitySet();
    OpenUIElement openInput;
    // While streaming: finds the strings no later text can change, on first use. Null after finish.
    private java.util.function.Supplier<Set<String>> settling;
    private Set<String> settledStrings;
    private boolean settledKnown;
    // Notices for unknown calls, by the element whose slot held them (UnknownSlots).
    private Map<OpenUIElement, List<UnknownSlots.Notice>> notices = Map.of();

    private static <T> Set<T> identitySet() { return Collections.newSetFromMap(new IdentityHashMap<>()); }

    boolean truncated(String value) { return !truncated.isEmpty() && value != null && truncated.contains(value); }
    boolean unsafe(OpenUIActionPlanValue plan) { return !unsafe.isEmpty() && unsafe.contains(plan); }
    boolean missingAction(OpenUIElement element) { return !missing.isEmpty() && missing.contains(element); }
    /** Whether no value of this frame is unfinished, so comparisons can skip the lookups. */
    boolean clean() { return truncated.isEmpty() && unsafe.isEmpty() && missing.isEmpty(); }

    void addNotices(OpenUIElement element, List<UnknownSlots.Notice> placed) {
        if (notices.isEmpty()) notices = new IdentityHashMap<>();
        notices.computeIfAbsent(element, key -> new ArrayList<>()).addAll(placed);
    }

    /** The notices placed in the slots of {@code element}, in slot order. */
    List<UnknownSlots.Notice> notices(OpenUIElement element) {
        return notices.isEmpty() ? List.of() : notices.getOrDefault(element, List.of());
    }

    void markTruncated(String value) { truncated.add(value); }
    void settling(java.util.function.Supplier<Set<String>> probe) { settling = probe; }

    /**
     * Whether {@code value}, a string of this frame, can no longer change: after the stream, any
     * string not cut off; while it streams, one the stream has gone past (see {@link Program}).
     */
    boolean settled(String value) {
        if (value == null) return false;
        if (settling == null) return !truncated(value);
        if (!settledKnown) {
            settledStrings = settling.get();
            settledKnown = true;
        }
        return settledStrings == null || settledStrings.contains(value);
    }
    void markUnsafe(OpenUIActionPlanValue plan) { unsafe.add(plan); }
    void markMissing(OpenUIElement element) { missing.add(element); }

    /** Whether an action reachable from {@code value} cannot run, including through nested elements. */
    boolean reachesUnsafe(OpenUIValue value) {
        return !clean() && reaches(value, Collections.newSetFromMap(new IdentityHashMap<>()));
    }

    private boolean reaches(OpenUIValue value, Set<OpenUIValue> seen) {
        if (value == null || !seen.add(value)) return false;
        if (value instanceof OpenUIActionPlanValue plan) return unsafe.contains(plan);
        if (value instanceof OpenUIElement element)
            return missing.contains(element) || reaches(element.getProps(), seen);
        if (value instanceof OpenUIObject object) {
            for (String key : object.getKeys()) if (reaches(object.get(key), seen)) return true;
        } else if (value instanceof OpenUIArray array) {
            for (OpenUIValue item : array.getItems()) if (reaches(item, seen)) return true;
        }
        return false;
    }
}
