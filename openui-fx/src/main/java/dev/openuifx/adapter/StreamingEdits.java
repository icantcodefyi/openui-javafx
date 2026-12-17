package dev.openuifx.adapter;

import com.openui.lang.Store;
import dev.openuifx.api.Binding;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/**
 * FX-thread metadata for a message. A reset replaces the store, so a new message never
 * inherits a revision or a preview. Values must not retain the store or its session.
 */
public final class StreamingEdits {
    // Host submissions can precede a user edit but run later in the same FX pulse.
    private static final AtomicLong sequence = new AtomicLong();
    private static final Map<Store, StreamingEdits> edits = new WeakHashMap<>();
    private final Map<String, Object> previews = new LinkedHashMap<>();
    private Set<String> hostKeys = Set.of();
    private long revision;

    private StreamingEdits() {}

    static StreamingEdits forSession(Session session) {
        return edits.computeIfAbsent(session.store, ignored -> new StreamingEdits());
    }

    public static Runnable hostUpdate(Session session, Map<String, ?> values) {
        Runnable update = session.stateUpdate(values);
        var keys = Set.copyOf(values.keySet());
        long issued = nextSequence();
        return () -> {
            update.run();
            var state = forSession(session);
            state.revision = issued;
            state.hostKeys = keys;
            state.previews.clear();
        };
    }

    static long nextSequence() { return sequence.incrementAndGet(); }
    long revision() { return revision; }

    Binding hostTarget(Binding prefix, String field) {
        // Never display an unrelated host value just because it shares a prefix.
        String target = "$" + field;
        return target.startsWith(prefix.stateName()) && hostKeys.contains(target) ? new Binding(target) : prefix;
    }

    // Page fields have historically been visible to getState immediately. Overlay the
    // preview until commit so a late binding never leaves a duplicate in the store.
    void preview(String field, Object value) { previews.put(field, value); }
    void clear(String field) { previews.remove(field); }

    public static Map<String, Object> snapshot(Session session) {
        var state = session.state();
        var pending = edits.get(session.store);
        if (pending == null || pending.previews.isEmpty() || !session.streaming()) return state;
        var result = new LinkedHashMap<>(state);
        result.putAll(pending.previews);
        return Collections.unmodifiableMap(result);
    }
}
