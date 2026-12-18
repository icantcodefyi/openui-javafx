package dev.openuifx.adapter;

import com.openui.lang.OpenUIObject;
import dev.openuifx.api.Binding;
import dev.openuifx.api.UINode;
import dev.openuifx.api.RenderContext.Draft;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.UnaryOperator;

import static dev.openuifx.adapter.Values.*;

/** Owned by one message. No control, render context or JavaFX node survives in a draft. */
public final class StreamingEdits {
    StreamingEdits() {}

    private static final AtomicLong sequence = new AtomicLong();
    private record Key(String form, String field, String provisionalPath) {
        String top() { return form == null ? field : form; }
    }
    private record Edit(long issued, Object value) {}
    private final Map<Key, Edit> drafts = new LinkedHashMap<>();
    private final Map<String, Key> paths = new HashMap<>();
    private final Map<String, Long> hostWrites = new HashMap<>();
    // Latest user or action write per state key, and per "form\0field" for form fields.
    private final Map<String, Long> userWrites = new HashMap<>();
    private long revision;

    static long nextSequence() { return sequence.incrementAndGet(); }

    void userWrite(String key) { userWrites.put(key, nextSequence()); }
    void userWrite(String form, String field) { userWrites.put(form + "\u0000" + field, nextSequence()); }
    long revision() { return revision; }

    /**
     * A host update runs at the next flush. A user edit made after the host call but before
     * that flush is newer and survives: a $variable keeps its value, and a form keeps the
     * edited fields while taking the host's other fields.
     */
    public static Runnable hostUpdate(Session session, Map<String, ?> values) {
        long issued = nextSequence();
        var keys = new HashSet<String>();
        Runnable update = session.stateUpdate(values, (key, value) -> {
            var state = session.edits;
            if (state.userWrites.getOrDefault(key, 0L) < issued) {
                keys.add(key);
                return value;
            }
            if (!(value instanceof OpenUIObject host) || !(session.store.get(key) instanceof OpenUIObject current)) return null;
            var merged = new LinkedHashMap<>(map(host));
            boolean fields = false;
            for (String field : current.getKeys()) {
                if (state.userWrites.getOrDefault(key + "\u0000" + field, 0L) <= issued) continue;
                merged.put(field, unwrap(current.get(field)));
                fields = true;
            }
            // A choice group bound to the variable rewrote all of it, like any other value.
            if (!fields) return null;
            keys.add(key);
            return of(merged);
        });
        return () -> {
            update.run();
            var state = session.edits;
            state.revision = issued;
            keys.forEach(key -> state.hostWrites.put(key, issued));
            state.drafts.entrySet().removeIf(e -> e.getKey().provisionalPath == null
                    && keys.contains(e.getKey().top()) && e.getValue().issued < issued);
            state.paths.values().removeIf(key -> !state.drafts.containsKey(key));
        };
    }

    Binding hostTarget(Binding prefix, String field) {
        String target = "$" + field;
        return target.startsWith(prefix.stateName()) && hostWrites.containsKey(target) ? new Binding(target) : prefix;
    }

    void defer(String path, String form, String field, boolean provisional, Object value) {
        var key = new Key(form, field, provisional ? path : null);
        paths.put(path, key);
        drafts.put(key, new Edit(nextSequence(), unwrap(of(value))));
    }

    // A path identifies an unfinished token only until its form/name or binding is known.
    Draft resolve(Session session, String path, String form, String field, Binding binding,
                  boolean provisional, UnaryOperator<Object> resolve) {
        if (drafts.isEmpty() || binding != null && !paths.containsKey(path)) return null;
        var key = new Key(form, field, provisional ? path : null);
        var prior = paths.getOrDefault(path, key);
        if (!Objects.equals(prior.form, form) || !prior.field.equals(field)
                && (prior.provisionalPath == null || !field.startsWith(prior.field))) prior = key;
        var edit = drafts.get(prior);
        if (edit == null) return null;
        String target = binding == null ? key.top() : binding.stateName();
        if (provisional && binding != null
                && hostWrites.getOrDefault(hostTarget(binding, field).stateName(), 0L) > edit.issued) return null;
        // A write made after the edit is newer than the draft: the host's, or the user's through another control.
        long user = binding != null || key.form == null ? userWrites.getOrDefault(target, 0L)
                : userWrites.getOrDefault(key.form + "\u0000" + field, 0L);
        if (!provisional && Math.max(hostWrites.getOrDefault(target, 0L), user) > edit.issued) {
            drafts.remove(prior);
            paths.remove(path);
            return null;
        }
        Object value = resolve.apply(edit.value);
        boolean commit = !provisional && (binding != null || !session.streaming());
        // The write lands during a render, which records no user write. Record the edit's own time,
        // so an older draft for the same binding that resolves later in this render gives way.
        if (commit && binding != null) userWrites.merge(target, edit.issued, Math::max);
        if (!key.equals(prior) || commit) {
            drafts.remove(prior);
            paths.remove(path);
            // Announce the draft once it is visible under its final key, if that changes getState().
            // Moving it to a binding whose name is still streaming only hides it for a while.
            if ((prior.provisionalPath != null || binding != null) && !provisional)
                watch(session, prior.provisionalPath == null ? prior.top() : null, key.top(), target);
        }
        if (!commit) {
            paths.put(path, key);
            drafts.put(key, new Edit(edit.issued, value));
        }
        return new Draft(value, commit);
    }

    Set<String> paths() { return paths.keySet(); }

    /** Whether no edit waits to be resolved: {@link #resolve} then answers null for every control. */
    boolean idle() { return drafts.isEmpty(); }

    // Top-level keys a draft moved into this frame, with the value getState() showed before.
    private final Map<String, Object> moved = new HashMap<>();

    private void watch(Session session, String... keys) {
        Map<String, Object> shown = null;
        for (String key : keys) {
            if (key == null || moved.containsKey(key)) continue;
            if (shown == null) shown = shown(session);
            moved.put(key, shown.get(key));
        }
    }

    /** Whether a draft that reached its final key this frame changed what getState() shows. */
    boolean moved(Session session) {
        if (moved.isEmpty()) return false;
        var shown = shown(session);
        boolean changed = moved.entrySet().stream().anyMatch(e -> !Objects.equals(shown.get(e.getKey()), e.getValue()));
        moved.clear();
        return changed;
    }

    // As snapshot(), without marking the rendering component as reading the host state.
    private Map<String, Object> shown(Session session) { return withDrafts(data(session.store.getSnapshot())); }

    /** {@code state} as getState() shows it, with each pending draft in place. */
    private Map<String, Object> withDrafts(Map<String, Object> state) {
        if (drafts.isEmpty()) return state;
        var result = new LinkedHashMap<>(state);
        result.putAll(overlay(state));
        return Collections.unmodifiableMap(result);
    }

    // A binding or field name may have completed while the panel was hidden.
    void resolveHidden(Session session, UINode node) {
        var prior = paths.get(node.key());
        String field = node.props().string("name");
        if (prior == null || field == null) return;
        var binding = node.props().binding("value");
        if (binding == null && prior.provisionalPath == null) return;
        var draft = resolve(session, node.key(), prior.form, field, binding, false, UnaryOperator.identity());
        if (draft == null) return;
        if (binding != null) session.write(binding.stateName(), of(draft.value()), false);
        else drafts.put(new Key(prior.form, field, null), new Edit(nextSequence(), draft.value()));
    }

    /**
     * A retry section replaced the answer the edits were made in. They go with it, as the
     * abandoned program's state does. Host updates and the revision they set are kept.
     */
    void abandon() {
        drafts.clear();
        paths.clear();
        userWrites.clear();
        moved.clear();
    }

    // Inactive panels have no component to perform the final write.
    void finish(Session session) {
        if (drafts.isEmpty()) return;
        overlay(session.state()).forEach((key, value) -> session.write(key, of(value), false));
        drafts.clear();
        paths.clear();
    }

    private Map<String, Object> overlay(Map<String, Object> state) {
        var changes = new LinkedHashMap<String, Object>();
        drafts.forEach((key, edit) -> {
            if (key.provisionalPath != null) return;
            var entry = unwrap(of(Map.of("value", of(edit.value))));
            if (key.form == null) changes.put(key.field, entry);
            else {
                var fields = new LinkedHashMap<String, Object>();
                if (changes.getOrDefault(key.form, state.get(key.form)) instanceof Map<?, ?> saved)
                    saved.forEach((name, value) -> fields.put((String) name, value));
                fields.put(key.field, entry);
                changes.put(key.form, Collections.unmodifiableMap(fields));
            }
        });
        return changes;
    }

    public static Map<String, Object> snapshot(Session session) { return session.edits.withDrafts(session.state()); }
}
