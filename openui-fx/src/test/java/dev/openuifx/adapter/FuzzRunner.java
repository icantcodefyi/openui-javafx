package dev.openuifx.adapter;

import com.openui.lang.OpenUIError;
import com.openui.lang.OpenUIErrorCode;
import dev.openuifx.OpenUIView;
import dev.openuifx.api.ActionEvent;
import dev.openuifx.api.Binding;
import dev.openuifx.api.UINode;
import dev.openuifx.components.support.ComponentFonts;
import javafx.application.Platform;
import javafx.scene.AccessibleAction;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.chart.Chart;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Executes one fuzz trace against a live OpenUIView and checks the streaming invariants after
 * every flush. A run is deterministic: it executes inside a single FX task, and queued FX
 * callbacks (tool results, deferred focus) are drained only right before each flush.
 */
final class FuzzRunner {
    static final long STALL_MS = Long.getLong("fuzz.stallMs", 2000);
    static final boolean TRACE = Boolean.getBoolean("fuzz.trace");
    static final long CASE_TIMEOUT_S = Long.getLong("fuzz.caseTimeoutSeconds", 120);

    /** Invariant names, as numbered in docs/streaming-report.md. */
    static final String EXCEPTION = "1-exception", RENDER_ERROR = "1-render-error", STALL = "1-stall",
            DRAFT = "2-draft-lost", FOCUS = "3-focus-lost", SELECTION = "3-selection-moved", TREE = "4-final-tree",
            ACTION = "5-truncated-action", LISTENER = "6-listener", PASSWORD = "7-password-exposed";

    record Violation(String invariant, String message, int step) {
        @Override public String toString() { return invariant + " at step " + step + ": " + message; }

        /** What a shrink must preserve: the invariant, and for exceptions their type. */
        String kind() {
            if (invariant.equals(EXCEPTION)) return invariant + " " + message.split("[:\\n]", 2)[0];
            // The leading words name the variant, e.g. "user value", "text", "control for".
            return invariant + " " + message.replaceAll("[\"\\d].*", "").strip().split(" ", 2)[0];
        }
    }

    record Outcome(Violation violation, List<FuzzStep> concrete, int flushes, int events) {}

    static {
        // Starts the toolkit. Posting a lambda of this class here would deadlock its initialization.
        try { Class.forName(FxHarness.class.getName()); } catch (ClassNotFoundException e) { throw new IllegalStateException(e); }
    }

    /** Runs a trace from a test thread, treating an FX thread that never returns as a stall. */
    static Outcome run(FuzzLib lib, List<FuzzStep> steps) throws Exception {
        var task = new FutureTask<>(() -> {
            warmFonts(steps);
            return new Execution(lib, steps).execute();
        });
        Platform.runLater(task);
        try {
            return task.get(CASE_TIMEOUT_S, TimeUnit.SECONDS);
        } catch (TimeoutException stalled) {
            throw new AssertionError("FX thread stalled for " + CASE_TIMEOUT_S + " s; the JVM cannot continue. Steps:\n"
                    + FuzzShrinker.repro("stall", lib, steps, null));
        }
    }

    /** Non-ASCII characters already laid out in the default font and every bundled face. FX thread only. */
    private static final Set<Integer> WARM_CHARACTERS = new HashSet<>();
    private static final java.util.regex.Pattern UNICODE_ESCAPE = java.util.regex.Pattern.compile("\\\\u([0-9a-fA-F]{4})");

    /**
     * Lays out every non-ASCII character a case can show before the case starts, outside the timed
     * flushes. The first glyph of a script that no bundled font covers, such as an emoji or kanji,
     * makes JavaFX load a system fallback font once per JVM, Apple Color Emoji on macOS. That cost
     * belongs to the toolkit. Which flush pays it depends on what ran earlier in the JVM and on the
     * machine's font cache. On a macOS CI runner it took the last flush of seed 7000978's replay
     * to 2.47 s, past STALL_MS. With the font already loaded, that flush takes 4 ms on a laptop.
     */
    static void warmFonts(List<FuzzStep> steps) {
        var text = new StringBuilder(String.join("", FuzzProgram.TEXT));
        for (var s : steps) {
            String source = s instanceof FuzzStep.Push p ? p.text() : s instanceof FuzzStep.Patch p ? p.text()
                    : s instanceof FuzzStep.Type t ? t.text()
                    : s instanceof FuzzStep.SetState set && set.values() != null ? set.values().toString() : "";
            text.append(source);
            // Program literals may spell a character as a Unicode escape.
            var escape = UNICODE_ESCAPE.matcher(source);
            while (escape.find()) text.append((char) Integer.parseInt(escape.group(1), 16));
        }
        var fresh = new StringBuilder();
        text.codePoints().filter(c -> c > 0x7e && WARM_CHARACTERS.add(c)).forEach(fresh::appendCodePoint);
        if (fresh.isEmpty()) return;
        ComponentFonts.ensureLoaded();
        var fonts = new ArrayList<>(List.of(Font.getDefault()));
        for (var family : List.of(ComponentFonts.SANS_FAMILY, ComponentFonts.MONO_FAMILY))
            for (var name : Font.getFontNames(family)) fonts.add(new Font(name, Font.getDefault().getSize()));
        var group = new Group();
        for (var font : fonts) {
            var line = new Text(fresh.toString());
            line.setFont(font);
            group.getChildren().add(line);
        }
        new Scene(group);
        group.applyCss();
        group.layout();
        group.getChildren().forEach(Node::getLayoutBounds);
    }

    /** Entry point of printed repros. */
    static void replay(FuzzLib lib, FuzzStep... steps) throws Exception {
        var outcome = run(lib, List.of(steps));
        if (outcome.violation() != null) throw new AssertionError(outcome.violation().toString());
    }

    private static final class Execution {
        record Expect(List<String> path, Object value, int step, Set<String> guard, Map<String, Integer> counts,
                      String key, String typed, Object queued, String owner, java.lang.ref.Reference<Node> typedNode) {}
        record Anchored(String key, String typed, int step, Map<String, Integer> counts, boolean date) {}
        record FocusMark(Scene scene, Node owner, String key, String text, int caret, int anchor) {}

        final FuzzLib lib;
        final List<FuzzStep> steps;
        final List<FuzzStep> concrete = new ArrayList<>();
        final Map<Node, UINode> rendered = new WeakHashMap<>();
        final OpenUIView view;
        final Stage stage = new Stage();
        final List<Map<String, Object>> fires = new ArrayList<>();
        final Map<List<String>, Expect> expects = new LinkedHashMap<>();
        final List<Anchored> anchored = new ArrayList<>();
        /** Every draft typed into a provisional field. A host write forgets anchored drafts, not that they were typed. */
        final List<Anchored> drafts = new ArrayList<>();
        /** Per step, the component of a value edit that getState() did not show yet, as its binding still streamed. */
        final Map<Integer, String> hiddenOwners = new HashMap<>();
        /** The last value the user gave each control, by component key. */
        final Map<String, Object> ownerValues = new HashMap<>();
        final List<int[]> hostWrites = new ArrayList<>();
        final List<Set<String>> hostKeys = new ArrayList<>();
        /** The last value the host set for each top-level key. */
        final Map<String, Object> hostValues = new HashMap<>();
        /** Per group path, the items the user toggled and the step of the last toggle. */
        final Map<String, Map<String, Integer>> userToggled = new HashMap<>();
        final List<Map.Entry<Integer, Set<String>>> patches = new ArrayList<>();
        final List<Map.Entry<Integer, Set<String>>> clickResets = new ArrayList<>();
        List<FocusMark> focus = List.of();
        Map<String, Object> flushedState;
        Map<String, Object> userValues = new HashMap<>();
        final Set<String> hostSinceFlush = new HashSet<>();
        /** Every value a user edit produced: a draft hidden by a redefinition may surface later. */
        final List<Object> entered = new ArrayList<>();
        /** Per group path, the items the user toggled and a host set while the group streamed. */
        final Map<String, Set<String>> toggled = new HashMap<>();
        /** Host values set since the last flush, which apply at the next one. */
        final Map<String, Object> queuedHost = new LinkedHashMap<>();
        boolean userEditPending, datePending, hiddenEdits, passive = true, finished, compared, firstFlush = true;
        int asyncPending, step, flushes, events;
        String clickedLabel, clickedKey;
        boolean clicking;
        Violation violation;

        Execution(FuzzLib lib, List<FuzzStep> steps) {
            this.lib = lib;
            this.steps = steps;
            view = new OpenUIView(lib.library(), lib.registry(rendered));
            stage.setScene(new Scene(view, 820, 760));
            stage.show();
            view.setToolProvider((tool, args) -> {
                if (clicking) checkStrings(List.of(args), "tool " + tool + " ran with truncated arguments");
                return CompletableFuture.completedFuture(response(tool, args));
            });
            view.addStateListener(snapshot -> {
                fires.add(snapshot);
                if (!snapshot.equals(view.getState()))
                    fail(LISTENER, "listener snapshot differs from getState(): " + snapshot + " vs " + view.getState());
                boolean committed = !userEditPending && datePending;
                if (committed) datePending = false;
                if (!userEditPending && !committed && !hiddenEdits && anchored.isEmpty() && asyncPending == 0 && !userDerived(snapshot))
                    fail(LISTENER, "state listener fired without a user edit (defaults or hydration): " + snapshot);
                userEditPending = false;
            });
            view.addActionListener(this::onAction);
            flushedState = view.getState();
        }

        /** Every change since the last flush carries a value the user entered, e.g. a draft moving to its binding. */
        boolean userDerived(Map<String, Object> snapshot) {
            var changed = changes(flushedState, snapshot);
            for (var key : flushedState.keySet()) if (!snapshot.containsKey(key)) changed.add(List.of(key));
            // A host write applied in the same flush rides along with the user's change.
            changed.removeIf(path -> hostSinceFlush.contains(path.get(0)));
            String source = view.getText();
            boolean any = false;
            for (var path : changed) {
                Object value = at(snapshot, path);
                // Items that streamed in after the edit may extend the user's value.
                boolean derived = expects.values().stream().anyMatch(e -> covers(value, e.value)
                        || path.get(0).startsWith("$") && e.value instanceof Map<?, ?> m && m.containsKey("value")
                                && toggledSince(value, m.get("value"), userToggled.getOrDefault(String.join("/", e.path), Map.of()),
                                Math.max(lastHostWrite(path.get(0)), lastHostWrite(e.path.get(0))))
                        || e.value instanceof Map<?, ?> m && m.containsKey("value") && covers(value, m.get("value"))
                        || e.typed != null && deepContains(value, e.typed))
                        || entered.stream().anyMatch(v -> meaningful(v) && covers(value, v)
                                || v instanceof Map<?, ?> m && meaningful(m.get("value")) && covers(value, m.get("value"))
                                || v instanceof String text && meaningful(text) && deepContains(value, text))
                        // The value the user last gave a control, "" included, reaching the binding that control
                        // took over: an emptied field is no less the user's edit than a typed one.
                        || value != null && path.size() == 1 && path.get(0).startsWith("$") && ownerValues.entrySet().stream()
                                .anyMatch(o -> same(value, o.getValue()) && binds(o.getKey(), path.get(0)))
                        // The user's own field entry leaving the state once a binding takes the field over.
                        || value == null && expects.values().stream().anyMatch(e -> e.path.size() >= path.size()
                                && e.path.subList(0, path.size()).equals(path))
                        // The same for a draft typed into a provisional field, which has no expectation: it
                        // showed under the form's name once the field name completed, and leaves it for the
                        // binding. A host write forgets anchored drafts, so this cannot rely on them.
                        || value == null && drafts.stream().anyMatch(d -> meaningful(d.typed)
                                && deepContains(at(flushedState, path), d.typed) && deepContains(snapshot, d.typed));
                if (derived) {
                    any = true;
                    continue;
                }
                // Changes that ride along with the user's: a field's own entry falling back to what the host
                // set once its draft moves to a binding, and a state declaration that streamed in the same frame.
                boolean fallback = value != null && same(value, at(hostValues, path));
                boolean declared = path.get(0).startsWith("$") && java.util.regex.Pattern.compile(
                        "(?m)^" + java.util.regex.Pattern.quote(path.get(0)) + "\\s*=").matcher(source).find();
                if (!fallback && !declared) return false;
            }
            return any;
        }

        /** covers() accepts anything for an empty expectation, so empty values say nothing. */
        static boolean meaningful(Object value) {
            return value != null && !"".equals(value) && !(value instanceof Map<?, ?> m && m.isEmpty());
        }

        static Object response(String tool, Map<String, Object> args) {
            if (tool.equals("list")) return List.of(Map.of("name", "Row A"), Map.of("name", "Row B"));
            return tool + ":" + new TreeMap<>(args);
        }

        Outcome execute() {
            var thread = Thread.currentThread();
            var previous = thread.getUncaughtExceptionHandler();
            thread.setUncaughtExceptionHandler((t, error) -> fail(EXCEPTION, trace(error)));
            // Animation pulses would flush the view at timing-dependent moments, e.g. while
            // callbacks drain. With the primary timer paused only explicit flushes run.
            var timer = com.sun.javafx.tk.Toolkit.getToolkit().getPrimaryTimer();
            timer.pause();
            try {
                for (step = 0; step < steps.size() && violation == null; step++) {
                    try {
                        apply(steps.get(step));
                        if (TRACE) System.out.println("FUZZ " + step + " " + steps.get(step).java() + " -> " + view.getState());
                    } catch (Throwable error) {
                        fail(EXCEPTION, trace(error));
                    }
                }
                if (violation == null && finished && !compared) {
                    step = steps.size() - 1;
                    try { compareFresh(); } catch (Throwable error) { fail(EXCEPTION, trace(error)); }
                }
            } finally {
                try {
                    view.reset();
                    view.flush();
                } catch (Throwable ignored) {}
                closeWindows(stage);
                stopAnimations(timer);
                timer.resume();
                thread.setUncaughtExceptionHandler(previous);
            }
            return new Outcome(violation, concrete, flushes, events);
        }

        void fail(String invariant, String message) {
            if (violation == null) violation = new Violation(invariant, message, step);
        }

        // ── Steps ──────────────────────────────────────────────────────────────

        void apply(FuzzStep s) {
            FuzzStep recorded = s;
            if (s instanceof FuzzStep.Push p) view.push(p.text());
            else if (s instanceof FuzzStep.Flush) flushAndCheck();
            else if (s instanceof FuzzStep.Finish) {
                view.finish();
                finished = true;
                compared = false;
            } else if (s instanceof FuzzStep.Patch p) {
                view.applyPatch(p.text());
                patches.add(Map.entry(step, new HashSet<>(FuzzSource.definitionCounts(p.text()).keySet())));
                passive = false;
            } else if (s instanceof FuzzStep.Theme t) view.setDark(t.dark());
            else if (s instanceof FuzzStep.SetState set) recorded = setState(set);
            else user(s);
            concrete.add(recorded);
        }

        FuzzStep setState(FuzzStep.SetState s) {
            var values = s.values() != null ? s.values() : resolve(s.mask(), s.seed());
            view.setState(values);
            if (!values.isEmpty()) {
                hostKeys.add(Set.copyOf(values.keySet()));
                hostWrites.add(new int[]{step});
                hostSinceFlush.addAll(values.keySet());
                queuedHost.putAll(values);
                hostValues.putAll(values);
                values.forEach((key, value) -> {
                    if (!(value instanceof Map<?, ?> m)) return;
                    if (key.startsWith("$") || m.containsKey("value")) toggled.computeIfAbsent(key, k -> new HashSet<>()).addAll(items(m));
                    else m.forEach((field, v) -> {
                        if (v instanceof Map<?, ?> f) toggled.computeIfAbsent(key + "/" + field, k -> new HashSet<>()).addAll(items(f));
                    });
                });
                // New row ids remount the rows of a table, focused cell included.
                if (values.values().stream().anyMatch(v -> v instanceof Boolean || hasRows(v))) passive = false;
                anchored.clear();
            }
            return new FuzzStep.SetState(0, 0, values);
        }

        Map<String, Object> resolve(long mask, long seed) {
            var state = view.getState();
            var random = new Random(seed);
            if (mask == -1) return state;
            var result = new LinkedHashMap<String, Object>();
            int i = 0;
            for (var entry : state.entrySet()) {
                if ((mask >>> (i++ % 62) & 1) != 0) result.put(entry.getKey(), mutate(entry.getValue(), random));
            }
            if ((mask & (1L << 62)) != 0) result.put("$fuzz", FuzzProgram.TEXT[random.nextInt(FuzzProgram.TEXT.length)]);
            return result;
        }

        /** Item names of a group value, wrapped in {value: ...} or not. */
        static Set<String> items(Map<?, ?> value) {
            Object inner = value.containsKey("value") ? value.get("value") : value;
            var names = new HashSet<String>();
            if (inner instanceof Map<?, ?> m) m.keySet().forEach(k -> names.add(String.valueOf(k)));
            return names;
        }

        /** A group value narrowed to the given items. Other values are returned unchanged. */
        static Object restrict(Object value, Set<String> items) {
            if (value instanceof Map<?, ?> m && m.size() == 1 && m.get("value") instanceof Map<?, ?> inner)
                return Map.of("value", restrict(inner, items));
            if (!(value instanceof Map<?, ?> m) || !m.values().stream().allMatch(v -> v instanceof Boolean)) return value;
            var result = new LinkedHashMap<String, Object>();
            m.forEach((k, v) -> { if (items.contains(String.valueOf(k))) result.put(String.valueOf(k), v); });
            return result;
        }

        static boolean hasRows(Object value) {
            if (value instanceof List<?> list) return list.stream().anyMatch(v -> v instanceof Map<?, ?> m && m.containsKey("id"));
            if (value instanceof Map<?, ?> map) return map.values().stream().anyMatch(Execution::hasRows);
            return false;
        }

        static Object mutate(Object value, Random random) {
            if (random.nextInt(4) == 0) return value;
            if (value instanceof String) return FuzzProgram.TEXT[random.nextInt(FuzzProgram.TEXT.length)];
            if (value instanceof Number) return (double) random.nextInt(100);
            if (value instanceof Boolean b) return !b;
            if (value instanceof Map<?, ?> map) {
                var result = new LinkedHashMap<String, Object>();
                map.forEach((k, v) -> result.put((String) k, mutate(v, random)));
                return result;
            }
            if (value instanceof List<?> list) {
                var result = new ArrayList<Object>();
                for (var item : list) result.add(mutate(item, random));
                return result;
            }
            return value;
        }

        void user(FuzzStep s) {
            events++;
            // With the pulse paused, skins (such as a DatePicker's editor) exist only after CSS.
            // A user sees and touches what the last pulse laid out.
            for (var root : roots()) {
                root.applyCss();
                root.layout();
            }
            boolean streaming = view.isStreaming();
            var before = view.getState();
            TextInputControl typedNode = null;
            Node target = null;
            String typed = null;
            boolean record = true;
            if (s instanceof FuzzStep.Type t) {
                var input = pick(textInputs(), t.target());
                if (input == null) return;
                input.requestFocus();
                int length = input.getLength();
                switch (t.mode()) {
                    case 0 -> input.selectAll();
                    case 1 -> input.end();
                    case 2 -> input.positionCaret(Math.floorMod(t.at(), length + 1));
                    default -> {}
                }
                String old = input.getText();
                input.replaceSelection(t.text());
                // Typing that leaves the text as it was (an empty insertion) edits nothing.
                if (!input.getText().equals(old)) {
                    typedNode = input;
                    typed = input.getText();
                }
            } else if (s instanceof FuzzStep.Select sel) {
                var input = pick(textInputs(), sel.target());
                if (input == null) return;
                input.requestFocus();
                int length = input.getLength();
                input.selectRange(Math.floorMod(sel.from(), length + 1), Math.floorMod(sel.to(), length + 1));
            } else if (s instanceof FuzzStep.Focus f) {
                var node = pick(focusable(), f.target());
                if (node != null) node.requestFocus();
            } else if (s instanceof FuzzStep.Click c) {
                var button = pick(buttons(), c.target());
                if (button == null) return;
                if (c.focus()) button.requestFocus();
                clickedLabel = button.getText();
                clickedKey = componentKey(button);
                clicking = true;
                try { button.fire(); } finally { clicking = false; clickedLabel = null; clickedKey = null; }
                if (!streaming) {
                    asyncPending = 3;
                    clickResets.add(Map.entry(step, resetTargets(view.getText())));
                    anchored.clear();
                    passive = false;
                }
                record = false;
            } else if (s instanceof FuzzStep.Tab t) {
                var trigger = pick(nodes(".openui-tab-trigger", Node.class), t.target());
                if (trigger == null) return;
                if (t.focus()) trigger.requestFocus();
                trigger.executeAccessibleAction(AccessibleAction.FIRE);
                passive = false;
            } else if (s instanceof FuzzStep.Expand e) {
                var trigger = pick(nodes(".openui-accordion-trigger", Node.class), e.target());
                if (trigger == null) return;
                if (e.focus()) trigger.requestFocus();
                trigger.executeAccessibleAction(AccessibleAction.FIRE);
                passive = false;
            } else if (s instanceof FuzzStep.Toggle t) {
                var node = pick(toggles(), t.target());
                if (node == null) return;
                target = node;
                node.requestFocus();
                if (node instanceof ButtonBase b) b.fire();
                else for (var type : List.of(KeyEvent.KEY_PRESSED, KeyEvent.KEY_RELEASED))
                    node.fireEvent(new KeyEvent(type, "", "Space", KeyCode.SPACE, false, false, false, false));
            } else if (s instanceof FuzzStep.Choose c) {
                var combo = pick(nodes(".combo-box-base", ComboBox.class), c.target());
                if (combo == null || combo.getItems().isEmpty()) return;
                target = combo;
                combo.requestFocus();
                combo.getSelectionModel().select(Math.floorMod(c.option(), combo.getItems().size()));
            } else if (s instanceof FuzzStep.Slide sl) {
                var slider = pick(nodes(".slider", Slider.class), sl.target());
                if (slider == null) return;
                target = slider;
                slider.requestFocus();
                slider.setValue(slider.getMin() + sl.fraction() * (slider.getMax() - slider.getMin()));
            } else if (s instanceof FuzzStep.Pick p) {
                var picker = pick(nodes(".date-picker", DatePicker.class), p.target());
                if (picker == null) return;
                target = picker;
                picker.requestFocus();
                picker.setValue(LocalDate.of(2026, 1, 1).plusDays(Math.floorMod(p.day(), 365)));
            } else throw new IllegalStateException(String.valueOf(s));
            // A date editor commits when it loses focus, and unparsed text goes then. Focus that comes
            // back before the next flush does not bring the text back.
            anchored.removeIf(a -> a.date && !((Object) control(a.key) instanceof TextInputControl editor
                    && (editor.isFocused() || editor.getParent().isFocused())));
            var after = view.getState();
            var changed = changes(before, after);
            // A tab or accordion switch can mount a field whose binding still streams, which hides its
            // draft until the binding completes. The host's value shows meanwhile, and is no user edit.
            // A click is different: its action may write the very value the host queued, and that is the user's.
            if (s instanceof FuzzStep.Tab || s instanceof FuzzStep.Expand)
                changed.removeIf(path -> same(at(after, path), at(hostValues, path)));
            if (!changed.isEmpty()) userEditPending = true;
            // A DatePicker commits its editor text when focus leaves, and the edit is announced then.
            if (typedNode != null && typedNode.getParent() instanceof DatePicker picker && changed.isEmpty()) {
                datePending = true;
                // The typed text replaces the picked date once it commits.
                String owner = componentKey(picker);
                if (owner != null) expects.values().removeIf(e -> owner.equals(e.owner));
            }
            // Controls that share a binding show the same value: this edit replaces a draft that showed the old one.
            for (var path : changed) {
                Object old = at(before, path);
                anchored.removeIf(a -> deepContains(old, a.typed));
            }
            // A value edit on a provisional control is announced once its statement completes.
            if (target != null && streaming) userEditPending = true;
            // An edit of a control whose name or binding still streams shows up in getState() later.
            if (target != null && streaming && changed.isEmpty()) {
                hiddenEdits = true;
                if ((Object) componentKey(target) instanceof String owner) hiddenOwners.put(step, owner);
            }
            if (target != null) {
                String owner = componentKey(target);
                if (owner != null) anchored.removeIf(a -> a.key.equals(owner) || a.key.startsWith(owner + "/"));
                // A newer edit of the same control replaces what it set before, even while hidden.
                if (owner != null) expects.values().removeIf(e -> owner.equals(e.owner));
            }
            if (!record) return;
            String key = typedNode == null ? null : keyOf(typedNode);
            String text = view.getText();
            var counts = FuzzSource.definitionCounts(text);
            if (key != null) expects.values().removeIf(e -> key.equals(e.key));
            String editedOwner = typedNode != null ? componentKey(typedNode) : target != null ? componentKey(target) : null;
            for (var path : changed) {
                Object value = at(after, path);
                userValues.put(String.join("/", path), value);
                if (editedOwner != null) ownerValues.put(editedOwner, inner(value));
                entered.add(value);
                Object expected = value;
                if (target != null && target.getUserData() instanceof String item)
                    userToggled.computeIfAbsent(String.join("/", path), k -> new HashMap<>()).put(item, step);
                if (streaming && target != null && target.getUserData() instanceof String item) {
                    // A choice edited while its group streams: siblings still showing a streamed
                    // default follow later defaults. Hold only the items the user or a host set.
                    var set = toggled.computeIfAbsent(String.join("/", path), k -> new HashSet<>());
                    set.add(item);
                    expected = restrict(value, set);
                }
                boolean typedHere = key != null && value != null && deepContains(value, typed);
                expects.put(path, new Expect(path, expected, step, guard(text, path), counts,
                        typedHere ? key : null, typedHere ? typed : null, at(queuedHost, path),
                        target != null ? componentKey(target) : null,
                        new java.lang.ref.WeakReference<>(typedNode != null ? typedNode : target)));
            }
            if (key != null) anchored.removeIf(a -> a.key.equals(key));
            if (key != null && changed.isEmpty() && typed != null && !typed.isEmpty() && streaming) {
                entered.add(typed);
                anchored.add(new Anchored(key, typed, step, counts, typedNode.getParent() instanceof DatePicker));
                drafts.add(anchored.get(anchored.size() - 1));
                userEditPending = true;
            }
        }

        static Set<String> resetTargets(String text) {
            var targets = new HashSet<String>();
            var m = java.util.regex.Pattern.compile("@(?:Set|Reset)\\(([^)]*)").matcher(text);
            while (m.find()) {
                var v = java.util.regex.Pattern.compile("\\$\\w+").matcher(m.group(1));
                while (v.find()) targets.add(v.group());
            }
            return targets;
        }

        // ── Flush and invariants ───────────────────────────────────────────────

        void flushAndCheck() {
            drain();
            drain();
            fires.clear();
            focus = focusMarks();
            long start = System.nanoTime();
            view.flush();
            long millis = (System.nanoTime() - start) / 1_000_000;
            flushes++;
            if (violation != null) return;
            if (!firstFlush && millis > STALL_MS) fail(STALL, "flush took " + millis + " ms");
            firstFlush = false;
            boolean streaming = view.isStreaming();
            var errors = streaming ? view.getStreamingErrors() : view.getErrors();
            for (OpenUIError error : errors) {
                if (error.getCode() == OpenUIErrorCode.RenderError)
                    fail(RENDER_ERROR, error.getComponent() + " " + error.getStatementId() + ": " + error.getMessage());
            }
            if (!lookupAll(".openui-render-error").isEmpty()) fail(RENDER_ERROR, "render error notice in the tree");
            var state = view.getState();
            String text = view.getText();
            checkDrafts(state, text, streaming);
            checkListener(state);
            checkFocus(text);
            checkPasswords(text, streaming);
            if (asyncPending > 0) asyncPending--;
            if (finished && !streaming && !compared && violation == null) {
                compareFresh();
                compared = true;
            }
            flushedState = view.getState();
            userValues = new HashMap<>();
            hostSinceFlush.clear();
            queuedHost.clear();
            passive = true;
        }

        void checkDrafts(Map<String, Object> state, String text, boolean streaming) {
            var counts = FuzzSource.definitionCounts(text);
            // A binding whose name is still streaming hides its field's value from getState() until it
            // completes; the field's own entry may show an older value meanwhile.
            boolean bindingOpen = streaming && OPEN_BINDING.matcher(text).find();
            String openName = streaming ? FuzzSource.openLiteral(text) : null;
            var moved = new ArrayList<Expect>();
            for (var it = expects.values().iterator(); it.hasNext(); ) {
                var e = it.next();
                if (invalidated(e.path.get(0), e.step, e.guard, e.counts, counts)) {
                    it.remove();
                    continue;
                }
                Object actual = at(state, e.path);
                if (covers(actual, e.value)) {
                    // checked below
                } else if (e.typed != null && otherCellsStreamed(actual, e.value, e.typed)) {
                    // In a table only the cell the user typed into is theirs: the other cells follow the stream.
                    it.remove();
                    moved.add(new Expect(e.path, actual, e.step, e.guard, e.counts, e.key, e.typed, null, e.owner, e.typedNode));
                    continue;
                } else if (startOfRange(actual, e.value)) {
                    // A picker that became a range keeps the picked date as its start.
                    it.remove();
                    moved.add(new Expect(e.path, actual, e.step, e.guard, e.counts, e.key, e.typed, null, e.owner, e.typedNode));
                    continue;
                } else if (droppedColumns(actual, e)) {
                    // A table whose program lost columns or rows, while streaming or at finish(), shows no cell
                    // for them. Like a dropped field, the user's cell goes with its column or row, and a kept row
                    // holds the program's value there. Every cell the table still shows keeps the user's value.
                    it.remove();
                    moved.add(new Expect(e.path, actual, e.step, e.guard, e.counts, e.key, e.typed, null, e.owner, e.typedNode));
                    continue;
                } else if (singleFromRange(actual, e)) {
                    // A range picker whose own redefinition made it single keeps the start date the user
                    // picked, or the end date when only that was picked.
                    it.remove();
                    moved.add(new Expect(e.path, actual, e.step, e.guard, e.counts, e.key, e.typed, null, e.owner, e.typedNode));
                    continue;
                } else if (narrowedToSingle(actual, e)) {
                    // A choice group whose own redefinition turned it from multiple to single keeps the
                    // user's last chosen item, the one value the new control can hold.
                    it.remove();
                    moved.add(new Expect(e.path, actual, e.step, e.guard, e.counts, e.key, e.typed, null, e.owner, e.typedNode));
                    continue;
                } else if (newerEdit(e, actual)) {
                    // A later edit of a control that shares the binding replaced this one.
                    it.remove();
                    continue;
                } else if (streaming && sameButIds(actual, e.value)) {
                    // A row id literal that streams replaces the placeholder id the edited row had.
                    it.remove();
                    moved.add(new Expect(e.path, actual, e.step, e.guard, e.counts, e.key, e.typed, null, e.owner, e.typedNode));
                    continue;
                } else if ((actual == null || same(actual, at(hostValues, e.path)))
                        && (hostBoundSince(text, e.path, e.step) || userBoundSince(text, e))) {
                    // The field took a $binding that the host or the user wrote after the edit: the later write wins,
                    // and the field's own entry keeps whatever the host gave it before.
                    it.remove();
                    continue;
                } else if ((Object) movedToBinding(state, text, e.path, e.value) instanceof String binding) {
                    // From now on the value lives in its binding, where later edits of the same control land.
                    it.remove();
                    Object value = ((Map<?, ?>) e.value).get("value");
                    if (!covers(state.get(binding), value)) value = state.get(binding);
                    moved.add(new Expect(List.of(binding), value, e.step, e.guard, e.counts, e.key, e.typed, null, e.owner, e.typedNode));
                    continue;
                } else if (held(state, e.key, e.typed, streaming) || bindingOpen
                        || streaming && actual == null && openName != null && e.path.get(e.path.size() - 1).startsWith(openName)) {
                    // A field whose name literal is streaming again (a redefinition) shows its value once the name completes.
                    continue;
                } else if (e.typed == null && e.owner != null && completed(actual, e.value)) {
                    // A choice made while its value literal streamed keeps the completed value: "v" becomes "v2".
                    it.remove();
                    moved.add(new Expect(e.path, actual, e.step, e.guard, e.counts, e.key, e.typed, null, e.owner, e.typedNode));
                    continue;
                } else if (itemsFromHost(actual, e.value, e.queued)) {
                    // While streaming, a choice group merges per item: the user's toggled item survives,
                    // and the others take a host write queued before the edit.
                    it.remove();
                    moved.add(new Expect(e.path, actual, e.step, e.guard, e.counts, e.key, e.typed, null, e.owner, e.typedNode));
                    continue;
                } else if (e.typed == null && toggledSince(inner(actual), inner(e.value),
                        userToggled.getOrDefault(String.join("/", e.path), Map.of()), lastHostWrite(e.path.get(0)))) {
                    // Items the user did not toggle hold what the host or the program gave them, which a
                    // completing value literal may replace: "v" set by the host becomes an unset "v2".
                    it.remove();
                    moved.add(new Expect(e.path, actual, e.step, e.guard, e.counts, e.key, e.typed, null, e.owner, e.typedNode));
                    continue;
                } else if ((Object) renamedItem(actual, e) instanceof Map<?, ?> renamed) {
                    // A choice toggled while its name literal streamed keeps its state under the completed
                    // name, which its control now carries. The next item may stream in under the old,
                    // still incomplete name: "" becomes "v0", and a new item "" follows with its default.
                    it.remove();
                    moved.add(new Expect(e.path, renamed, e.step, e.guard, e.counts, e.key, e.typed, null, e.owner, e.typedNode));
                    continue;
                } else if (itemsRemoved(actual, e.value)) {
                    // A redefinition that drops items drops their entries; the items it kept hold the user's values.
                    it.remove();
                    moved.add(new Expect(e.path, actual, e.step, e.guard, e.counts, e.key, e.typed, null, e.owner, e.typedNode));
                    continue;
                } else {
                    fail(DRAFT, "user value " + e.value + " at " + e.path + " (edited at step " + e.step + ") became " + actual);
                    return;
                }
                if (e.key != null) {
                    var node = control(e.key);
                    // A cell is found by its position in the component, which a remount may give another row.
                    if (e.key.contains("/") && node != e.typedNode.get()) node = null;
                    // A redefinition can give the statement a control for another field.
                    if (node != null && !e.path.get(e.path.size() - 1).startsWith("$") && rendered.get(node) != null
                            && (Object) rendered.get(node).props().string("name") instanceof String name
                            && !name.startsWith(e.path.get(e.path.size() - 1))) node = null;
                    // So can a redefinition or a patch that renames the form around it: form values are kept
                    // under the form's name (§5.3), so the control now shows another form's field, and the
                    // user's value stays under the old name.
                    if (node != null && e.path.size() > 1 && !e.path.get(0).startsWith("$")
                            && (Object) formOf(node) instanceof String form && !form.startsWith(e.path.get(0))) node = null;
                    // While a binding name streams the control shows that binding, and the draft waits for the name.
                    if (node != null && !bindingOpen && !node.getText().equals(e.typed) && covers(actual, e.value)
                            && !numberShown(node, e.typed)) {
                        fail(DRAFT, "control for " + e.path + " shows " + FuzzStep.quote(node.getText())
                                + " instead of the typed " + FuzzStep.quote(e.typed));
                        return;
                    }
                }
            }
            for (var e : moved) expects.put(e.path, e);
            for (var it = anchored.iterator(); it.hasNext(); ) {
                var a = it.next();
                if (redefined(a.counts, counts, null) || patchedSince(a.step, null)) {
                    it.remove();
                    continue;
                }
                if (!held(state, a.key, a.typed, streaming)) {
                    var node = control(a.key);
                    // A detached control may be in a hidden panel or replaced while its statement streams:
                    // judge it once it renders again. Unparsed date text is no value: it lasts while its editor
                    // is focused, and goes when the editor commits or is removed.
                    if (a.date && (node == null || !node.isFocused() && !node.getParent().isFocused())) {
                        it.remove();
                        continue;
                    }
                    if (node == null && streaming) continue;
                    // The field took a $binding that the user wrote through another control after typing here,
                    // or that a newer draft reached: that later edit wins over this draft, and the field shows it.
                    if (node != null && newerThroughBinding(a, node, state)) {
                        it.remove();
                        continue;
                    }
                    fail(DRAFT, "text " + FuzzStep.quote(a.typed) + " typed at step " + a.step + " into a provisional field is "
                            + (node == null ? "not shown" : "shown as " + FuzzStep.quote(node.getText()))
                            + (streaming ? "" : " and not in getState(): " + state));
                    return;
                }
            }
            if (!streaming) {
                anchored.clear();
                hiddenEdits = false;
            }
        }

        /** The rendered UINode key of a control, or of the component that contains it. */
        String keyOf(Node node) {
            for (Node n = node; n != null; n = n.getParent()) {
                var ui = rendered.get(n);
                if (ui != null) return ui.key() + (n == node ? "" : "/" + List.copyOf(n.lookupAll(".text-input")).indexOf(node));
            }
            return null;
        }

        /** The name of the form a control renders in, or null outside a form. */
        String formOf(Node node) {
            for (Node n = node.getParent(); n != null; n = n.getParent()) {
                var ui = rendered.get(n);
                if (ui != null && ui.type().equals("Form")) return ui.props().string("name");
            }
            return null;
        }

        /** The rendered UINode key of the component that contains a control. */
        String componentKey(Node node) {
            for (Node n = node; n != null; n = n.getParent()) {
                var ui = rendered.get(n);
                if (ui != null) return ui.key();
            }
            return null;
        }

        /** The attached control rendered for the key of a (possibly detached) control. */
        Node live(Node owner, String key) {
            if (key == null) return null;
            if (owner instanceof TextInputControl) return control(key);
            String base = key.replaceFirst("/-?\\d+$", "");
            for (var entry : rendered.entrySet())
                if (entry.getValue().key().equals(base) && attached(entry.getKey())) {
                    // A choice belongs to its item: a group that dropped the item no longer shows the control.
                    if (owner.getUserData() instanceof String item && !hasItem(entry.getKey(), item)) return null;
                    return entry.getKey();
                }
            return null;
        }

        static boolean hasItem(Node node, String item) {
            if (item.equals(node.getUserData())) return true;
            if (node instanceof Parent parent) for (var child : parent.getChildrenUnmodifiable()) if (hasItem(child, item)) return true;
            return false;
        }

        /** The attached text control rendered for key, which may be a replacement of the typed one. */
        TextInputControl control(String key) {
            if (key == null) return null;
            for (var node : lookupAll(".text-input"))
                if (node instanceof TextInputControl input && key.equals(keyOf(input)) && attached(input)) return input;
            return null;
        }

        /** Typed text remains in its control while streaming, and in getState() once finished. */
        boolean held(Map<String, Object> state, String key, String typed, boolean streaming) {
            if (typed == null) return false;
            var node = control(key);
            // A date editor's text becomes state only once it parses; until then it is a draft the editor keeps.
            if (!streaming) return deepContains(state, typed)
                    || node != null && node.getParent() instanceof DatePicker && node.getText().equals(typed);
            return node != null && node.getText().equals(typed) || deepContains(state, typed);
        }

        static boolean completed(Object actual, Object expected) {
            if (actual instanceof Map<?, ?> a && expected instanceof Map<?, ?> e && a.size() == 1 && e.size() == 1
                    && a.containsKey("value") && e.containsKey("value")) return completed(a.get("value"), e.get("value"));
            return actual instanceof String a && expected instanceof String e && a.startsWith(e) && !a.equals(e);
        }

        /** Every item where actual departs from the user's group value holds the queued host value instead. */
        static boolean itemsFromHost(Object actual, Object expected, Object queued) {
            if (queued == null) return false;
            if (actual instanceof Map<?, ?> a && a.containsKey("value") && expected instanceof Map<?, ?> e
                    && queued instanceof Map<?, ?> q) return itemsFromHost(a.get("value"), e.get("value"), q.get("value"));
            if (!(actual instanceof Map<?, ?> a) || !(expected instanceof Map<?, ?> e) || !(queued instanceof Map<?, ?> q)) return false;
            boolean differs = false;
            for (var entry : e.entrySet()) {
                Object now = a.get(entry.getKey());
                if (same(now, entry.getValue())) continue;
                if (!q.containsKey(entry.getKey()) || !same(now, q.get(entry.getKey()))) return false;
                differs = true;
            }
            return differs && a.keySet().containsAll(e.keySet());
        }

        /** The $binding a field value moved to once the binding streamed in, or null. */
        String movedToBinding(Map<String, Object> state, String text, List<String> path, Object expected) {
            // The field's own entry may keep an older value once a binding takes over.
            if (!(expected instanceof Map<?, ?> entry) || !entry.containsKey("value")) return null;
            // Another binding can hold an equal value: prefer the ones the field's call names.
            var named = state.keySet().stream().filter(key -> key.startsWith("$") && names(text, path, key)).toList();
            // A choice group moving to its binding keeps the items the user toggled; the others take the binding's value.
            // A host write to the binding after a toggle is newer than it.
            var toggles = userToggled.getOrDefault(String.join("/", path), Map.of());
            return state.entrySet().stream().filter(e -> e.getKey().startsWith("$") && entry.get("value") != null
                            && (named.isEmpty() || named.contains(e.getKey())) && (covers(e.getValue(), entry.get("value"))
                            || named.contains(e.getKey()) && sameItems(e.getValue(), entry.get("value"), toggles,
                                    Math.max(lastHostWrite(e.getKey()), lastHostWrite(path.get(0))))))
                    .map(Map.Entry::getKey).findFirst().orElse(null);
        }

        boolean userBoundSince(String text, Expect e) {
            return expects.values().stream().anyMatch(o -> o.step > e.step && o.path.size() == 1
                    && o.path.get(0).startsWith("$") && names(text, e.path, o.path.get(0)));
        }

        boolean newerThroughBinding(Anchored a, TextInputControl node, Map<String, Object> state) {
            UINode ui = null;
            for (Node n = node; n != null && ui == null; n = n.getParent()) ui = rendered.get(n);
            var binding = ui == null ? null : ui.props().binding("value");
            if (binding == null) return false;
            String name = binding.stateName();
            Object now = state.get(name);
            return now instanceof String text && text.equals(node.getText()) && (expects.values().stream()
                    .anyMatch(o -> o.step > a.step && o.path.equals(List.of(name)) && same(o.value, now))
                    || drafts.stream().anyMatch(d -> d.step > a.step && meaningful(d.typed) && text.contains(d.typed)));
        }

        boolean newerEdit(Expect e, Object actual) {
            if (actual == null) return false;
            // A draft typed later reached the shared binding, even one a host write since made the checks stop holding.
            if (drafts.stream().anyMatch(a -> a.step > e.step && meaningful(a.typed) && deepContains(actual, a.typed))) return true;
            // A toggle or slide made later in a control whose $binding still streamed reaches that binding once the
            // name completes, as a later typed draft does (bug 22).
            if (e.path.size() == 1 && e.path.get(0).startsWith("$") && hiddenOwners.entrySet().stream()
                    .anyMatch(h -> h.getKey() > e.step && binds(h.getValue(), e.path.get(0)))) return true;
            return expects.values().stream().anyMatch(o -> o != e && o.step > e.step && meaningful(o.value)
                    && (covers(actual, o.value) || o.value instanceof Map<?, ?> m && meaningful(m.get("value")) && covers(actual, m.get("value"))));
        }

        /** Whether the rendered component with this key binds the $variable in one of its properties. */
        boolean binds(String owner, String name) {
            for (var ui : rendered.values()) {
                if (!ui.key().equals(owner)) continue;
                for (String prop : ui.props().names())
                    if ((Object) ui.props().binding(prop) instanceof Binding b && name.equals(b.stateName())) return true;
            }
            return false;
        }

        /**
         * A number cell the user left shows the number its text parsed to, as react-ui shows a
         * saved cell: the typed " 12.5" or "012.5" reads "12.5".
         */
        static boolean numberShown(TextInputControl node, String typed) {
            if (node.isFocused() || !node.getStyleClass().contains("openui-inline-number")) return false;
            String shown = node.getText();
            try {
                return shown.equals(shown.trim()) && Double.parseDouble(shown) == Double.parseDouble(typed.trim());
            } catch (NumberFormatException e) {
                return false;
            }
        }

        /** Rows with the same ids where every cell that differs is one the typed text is not in, and the typed cell kept it. */
        static boolean otherCellsStreamed(Object actual, Object expected, String typed) {
            if (actual instanceof Map<?, ?> a && expected instanceof Map<?, ?> e && a.containsKey("value") && e.containsKey("value"))
                return otherCellsStreamed(a.get("value"), e.get("value"), typed);
            if (!(actual instanceof List<?> a) || !(expected instanceof List<?> e) || a.size() != e.size() || typed.isEmpty()) return false;
            boolean typedKept = false;
            for (int i = 0; i < e.size(); i++) {
                if (!(a.get(i) instanceof Map<?, ?> ra) || !(e.get(i) instanceof Map<?, ?> re) || !same(ra.get("id"), re.get("id"))
                        || !(ra.get("values") instanceof List<?> va) || !(re.get("values") instanceof List<?> ve) || va.size() < ve.size()) return false;
                for (int c = 0; c < ve.size(); c++) {
                    boolean mine = deepContains(ve.get(c), typed);
                    if (mine && same(va.get(c), ve.get(c))) typedKept = true;
                    else if (mine || !(ve.get(c) instanceof String) && ve.get(c) != null) return false;
                }
            }
            return typedKept;
        }

        static boolean startOfRange(Object actual, Object expected) {
            if (actual instanceof Map<?, ?> a && expected instanceof Map<?, ?> e && a.containsKey("value") && e.containsKey("value"))
                return startOfRange(a.get("value"), e.get("value"));
            return expected instanceof String date && actual instanceof Map<?, ?> range && date.equals(range.get("from"))
                    && range.get("to") == null;
        }

        /**
         * The user's table value, less the rows and columns that a rendered table of the same name no
         * longer has. The program owns its rows, including deletions of rows the user edited.
         */
        boolean droppedColumns(Object actual, Expect e) {
            if (!(inner(actual) instanceof List<?> rows) || !(inner(e.value) instanceof List<?> mine)) return false;
            String field = e.path.get(e.path.size() - 1);
            for (var entry : rendered.entrySet()) {
                var ui = entry.getValue();
                if (!ui.type().equals("EditableTable") || !field.equals(ui.props().string("name")) || !attached(entry.getKey())) continue;
                var ids = new HashSet<Object>();
                for (Object row : ui.props().list("data")) if (row instanceof Map<?, ?> m) ids.add(normal(m.get("id")));
                if (shrank(rows, mine, ui.props().list("columns").size(), ids)) return true;
            }
            return false;
        }

        static boolean shrank(List<?> rows, List<?> mine, int columns, Set<Object> ids) {
            var byId = new HashMap<Object, Map<?, ?>>();
            for (Object row : rows) {
                if (!(row instanceof Map<?, ?> a)) return false;
                byId.put(normal(a.get("id")), a);
            }
            boolean differs = false;
            for (Object row : mine) {
                if (!(row instanceof Map<?, ?> m) || !(m.get("values") instanceof List<?> vm)) return false;
                var a = byId.remove(normal(m.get("id")));
                if (a == null) {
                    // A deleted row: the program no longer has it.
                    if (ids.contains(normal(m.get("id")))) return false;
                    differs = true;
                    continue;
                }
                if (!(a.get("values") instanceof List<?> va)) return false;
                for (int c = 0; c < Math.max(va.size(), vm.size()); c++) {
                    if (same(c < va.size() ? va.get(c) : null, c < vm.size() ? vm.get(c) : null)) continue;
                    if (c < columns) return false;
                    differs = true;
                }
            }
            return differs && byId.isEmpty();
        }

        /** The user's range narrowed to one date, and the picker the user edited is no longer a range. */
        boolean singleFromRange(Object actual, Expect e) {
            if (e.owner == null || !(inner(e.value) instanceof Map<?, ?> range) || !range.containsKey("from")
                    || !range.containsKey("to")) return false;
            Object kept = range.get("from") != null ? range.get("from") : range.get("to");
            if (kept == null || !same(inner(actual), kept)) return false;
            for (var entry : rendered.entrySet()) {
                var ui = entry.getValue();
                if (e.owner.equals(ui.key()) && attached(entry.getKey()) && ui.type().equals("DatePicker")
                        && !"range".equalsIgnoreCase(ui.props().string("mode"))) return true;
            }
            return false;
        }

        /**
         * The user's list narrowed to its last item, and the group the user edited now renders as
         * "single". Another control on the same field that only defaults to single does not count.
         */
        boolean narrowedToSingle(Object actual, Expect e) {
            if (e.owner == null || !(inner(e.value) instanceof List<?> list) || list.isEmpty()
                    || !same(inner(actual), list.get(list.size() - 1))) return false;
            String field = e.path.get(e.path.size() - 1);
            for (var entry : rendered.entrySet()) {
                var ui = entry.getValue();
                if ((e.owner.equals(ui.key()) || e.owner.startsWith(ui.key() + "#")) && attached(entry.getKey())
                        && field.equals(ui.props().string("name")) && "single".equals(ui.props().string("type"))) return true;
            }
            return false;
        }

        /** Equal apart from the values of "id" keys, which differ somewhere. */
        static boolean sameButIds(Object actual, Object expected) {
            return !same(actual, expected) && same(withoutIds(actual), withoutIds(expected));
        }

        static Object withoutIds(Object value) {
            if (value instanceof Map<?, ?> m) {
                var copy = new TreeMap<String, Object>();
                m.forEach((k, v) -> { if (!"id".equals(k)) copy.put(String.valueOf(k), withoutIds(v)); });
                return copy;
            }
            if (value instanceof List<?> l) return l.stream().map(FuzzRunner.Execution::withoutIds).toList();
            return value;
        }

        /** Whether actual holds expected's value for each of the given items. */
        static Object inner(Object value) {
            return value instanceof Map<?, ?> m && m.containsKey("value") ? m.get("value") : value;
        }

        /**
         * The user's group value with the toggled item under the name its control carries now, when
         * that name completes the old one and actual holds the user's value there; otherwise null.
         */
        Map<?, ?> renamedItem(Object actual, Expect e) {
            if (e.typed != null || !((Object) e.typedNode.get() instanceof Node control) || control instanceof TextInputControl
                    || !attached(control) || !(control.getUserData() instanceof String name)) return null;
            if (!(inner(e.value) instanceof Map<?, ?> expected) || !(inner(actual) instanceof Map<?, ?> now)
                    || expected.containsKey(name) || !now.containsKey(name)) return null;
            var items = new LinkedHashMap<String, Object>();
            String old = null;
            for (var entry : expected.entrySet()) {
                String item = String.valueOf(entry.getKey());
                if (old == null && name.startsWith(item) && same(now.get(name), entry.getValue())) {
                    old = item;
                    items.put(name, entry.getValue());
                } else items.put(item, entry.getValue());
            }
            if (old == null) return null;
            Map<?, ?> value = e.value instanceof Map<?, ?> m && m.containsKey("value") ? Map.of("value", items) : items;
            if (!covers(actual, value)) return null;
            var toggles = userToggled.get(String.join("/", e.path));
            if (toggles != null && toggles.containsKey(old)) toggles.put(name, toggles.remove(old));
            return value;
        }

        /** Whether actual is expected without some of its items, and keeps the value of every item it still has. */
        static boolean itemsRemoved(Object actual, Object expected) {
            if (actual instanceof Map<?, ?> a && expected instanceof Map<?, ?> e && a.containsKey("value") && e.containsKey("value"))
                return itemsRemoved(a.get("value"), e.get("value"));
            if (!(actual instanceof Map<?, ?> a) || !(expected instanceof Map<?, ?> e) || a.isEmpty()) return false;
            boolean dropped = false;
            for (var item : e.entrySet()) {
                if (!a.containsKey(item.getKey())) dropped = true;
                else if (!same(a.get(item.getKey()), item.getValue())) return false;
            }
            return dropped && e.keySet().containsAll(a.keySet());
        }

        static boolean sameItems(Object actual, Object expected, Map<String, Integer> toggles, int since) {
            if (!(actual instanceof Map<?, ?> a) || !(expected instanceof Map<?, ?> e) || toggles.isEmpty()) return false;
            for (var toggle : toggles.entrySet())
                if (toggle.getValue() > since && e.containsKey(toggle.getKey()) && !same(a.get(toggle.getKey()), e.get(toggle.getKey()))) return false;
            return true;
        }

        /** Whether actual holds the user's value for some item toggled after since, and for every such item. */
        static boolean toggledSince(Object actual, Object expected, Map<String, Integer> toggles, int since) {
            return toggles.values().stream().anyMatch(step -> step > since) && sameItems(actual, expected, toggles, since);
        }

        int lastHostWrite(String key) {
            int last = -1;
            for (int i = 0; i < hostWrites.size(); i++) if (hostKeys.get(i).contains(key)) last = hostWrites.get(i)[0];
            return last;
        }

        /** Whether a call whose first argument is the field at path mentions key. */
        static boolean names(String text, List<String> path, String key) {
            String open = "(\"" + path.get(path.size() - 1) + "\"";
            var mention = java.util.regex.Pattern.compile(java.util.regex.Pattern.quote(key) + "\\b");
            var statements = FuzzSource.statements(text);
            for (int at = text.indexOf(open); at >= 0; at = text.indexOf(open, at + 1)) {
                // Error recovery may close the call elsewhere: look up to the end of its statement too.
                int from = at;
                int end = statements.stream().filter(st -> st.start() <= from && from < st.end()).mapToInt(FuzzSource.Span::end).findFirst().orElse(text.length());
                if (mention.matcher(call(text, at)).find() || mention.matcher(text.substring(at, end)).find()) return true;
            }
            return false;
        }

        /** The text of the call that opens at start, up to its closing parenthesis or the end. */
        static String call(String text, int start) {
            int depth = 0;
            boolean string = false;
            for (int i = start; i < text.length(); i++) {
                char c = text.charAt(i);
                if (string) {
                    if (c == '\\') i++;
                    else if (c == '"') string = false;
                } else if (c == '"') string = true;
                else if (c == '(' || c == '[' || c == '{') depth++;
                else if ((c == ')' || c == ']' || c == '}') && --depth == 0) return text.substring(start, i + 1);
            }
            return text.substring(start);
        }

        /** Text that ends inside a $binding reference, whose name may still grow. */
        static final java.util.regex.Pattern OPEN_BINDING = java.util.regex.Pattern.compile("\\$\\w*\\s*$");

        /** A host write after the edit to a $binding that the field at path now names in its call. */
        boolean hostBoundSince(String text, List<String> path, int since) {
            for (int i = 0; i < hostWrites.size(); i++) {
                if (hostWrites.get(i)[0] <= since) continue;
                for (String key : hostKeys.get(i)) if (key.startsWith("$") && names(text, path, key)) return true;
            }
            return false;
        }

        boolean invalidated(String top, int since, Set<String> guard, Map<String, Integer> then, Map<String, Integer> now) {
            for (int i = 0; i < hostWrites.size(); i++)
                if (hostWrites.get(i)[0] > since && hostKeys.get(i).contains(top)) return true;
            for (var reset : clickResets) if (reset.getKey() > since && reset.getValue().contains(top)) return true;
            return redefined(then, now, guard) || patchedSince(since, guard);
        }

        static boolean redefined(Map<String, Integer> then, Map<String, Integer> now, Set<String> guard) {
            for (var entry : now.entrySet()) {
                if (guard != null && !guard.contains(entry.getKey())) continue;
                if (entry.getValue() > then.getOrDefault(entry.getKey(), 1)) return true;
            }
            return false;
        }

        boolean patchedSince(int since, Set<String> guard) {
            for (var patch : patches) {
                if (patch.getKey() <= since) continue;
                if (guard == null || patch.getValue().stream().anyMatch(guard::contains)) return true;
            }
            return false;
        }

        /** Statements whose redefinition may legitimately drop a value at path: its field, form and their ancestors. */
        static Set<String> guard(String text, List<String> path) {
            var spans = FuzzSource.statements(text);
            var sources = new LinkedHashMap<String, String>();
            for (var span : spans) sources.merge(span.name(), text.substring(span.start(), span.end()), String::concat);
            var marks = new ArrayList<String>();
            for (String part : path) marks.add(part.startsWith("$") ? part : "\"" + part + "\"");
            var guard = new HashSet<String>();
            sources.forEach((name, source) -> {
                for (String mark : marks) if (source.contains(mark)) guard.add(name);
            });
            boolean grew = true;
            while (grew) {
                grew = false;
                for (var entry : sources.entrySet()) {
                    if (guard.contains(entry.getKey())) continue;
                    for (String member : List.copyOf(guard)) {
                        if (java.util.regex.Pattern.compile("(?<![\\w$])" + java.util.regex.Pattern.quote(member) + "(?!\\w)")
                                .matcher(entry.getValue().substring(entry.getValue().indexOf('=') + 1)).find()) {
                            guard.add(entry.getKey());
                            grew = true;
                            break;
                        }
                    }
                }
            }
            guard.add("root");
            return guard;
        }

        void checkListener(Map<String, Object> state) {
            if (violation != null || !fires.isEmpty()) return;
            for (var entry : userValues.entrySet()) {
                var path = List.of(entry.getKey().split("/"));
                Object now = at(state, path);
                if (same(now, entry.getValue()) && !same(at(flushedState, path), now)) {
                    fail(LISTENER, "user edit of " + path + " to " + now + " changed getState() without notifying the state listener");
                    return;
                }
            }
        }

        void checkFocus(String text) {
            if (violation != null || !passive) return;
            for (var mark : focus) {
                var window = mark.scene.getWindow();
                if (window == null || !window.isShowing()) continue;
                var owner = mark.scene.getFocusOwner();
                if (owner == null || owner.getScene() != mark.scene || !shown(owner)) {
                    // The program may drop the control; focus must survive while its key still renders.
                    // A redefinition can give the key a control for another field, which drops the user's.
                    if (mark.owner.getScene() == null && (live(mark.owner, mark.key) == null
                            || otherField(mark.owner, live(mark.owner, mark.key)))) continue;
                    fail(FOCUS, "focus left " + describe(mark.owner) + " for "
                            + (owner == null ? "nothing" : describe(owner) + (owner.getScene() == null ? " (detached)" : " (hidden)")));
                    return;
                }
                if (owner == mark.owner && owner instanceof TextInputControl input && mark.text != null
                        && input.getText().equals(mark.text)
                        && (input.getCaretPosition() != mark.caret || input.getAnchor() != mark.anchor)) {
                    fail(SELECTION, "selection of " + describe(owner) + " moved from " + mark.anchor + ".." + mark.caret
                            + " to " + input.getAnchor() + ".." + input.getCaretPosition());
                    return;
                }
            }
        }

        boolean otherField(Node before, Node now) {
            String was = fieldName(before), is = fieldName(now);
            return was != null && is != null && !is.startsWith(was);
        }

        String fieldName(Node node) {
            for (Node n = node; n != null; n = n.getParent()) {
                var ui = rendered.get(n);
                if (ui != null) return ui.props().string("name");
            }
            return null;
        }

        List<FocusMark> focusMarks() {
            var marks = new ArrayList<FocusMark>();
            for (var root : roots()) {
                var scene = root.getScene();
                if (scene == null) continue;
                var owner = scene.getFocusOwner();
                if (owner == null || owner.getScene() != scene || !editable(owner) || !shown(owner)) continue;
                if (owner instanceof TextInputControl input)
                    marks.add(new FocusMark(scene, owner, keyOf(owner), input.getText(), input.getCaretPosition(), input.getAnchor()));
                else marks.add(new FocusMark(scene, owner, keyOf(owner), null, 0, 0));
            }
            return marks;
        }

        static boolean editable(Node node) {
            return node instanceof TextInputControl t && t.isEditable() || node instanceof ComboBoxBase<?>
                    || node instanceof Slider || node instanceof CheckBox || node instanceof RadioButton;
        }

        void checkPasswords(String text, boolean streaming) {
            if (violation != null) return;
            FuzzSource.Call input = null;
            for (var call : FuzzSource.openCalls(text)) if (call.type().equals("Input")) input = call;
            if (input == null) return;
            String name = FuzzSource.stringArg(input.args().get(0));
            // A complete Input elsewhere may share the name: only a unique name identifies the open call.
            if (name == null || callsNamed(text, "Input", name) > 1) return;
            // While a redefinition streams, the parser keeps the earlier complete definition.
            int at = input.start();
            var statement = FuzzSource.statements(text).stream().filter(s -> s.start() <= at && at < s.end()).findFirst();
            if (statement.isPresent() && FuzzSource.definitionCounts(text).getOrDefault(statement.get().name(), 0) > 1) return;
            boolean ambiguous;
            if (input.args().size() < 3) ambiguous = streaming;
            else {
                String raw = input.args().get(2).strip();
                String type = FuzzSource.stringArg(raw);
                if (raw.isEmpty()) ambiguous = streaming;
                else if (type == null) ambiguous = false;
                else if (FuzzSource.terminated(raw)) ambiguous = type.equalsIgnoreCase("password");
                else ambiguous = "password".startsWith(type.toLowerCase(Locale.ROOT)) && (streaming || !type.isEmpty());
            }
            if (!ambiguous) return;
            for (var node : lookupAll(".openui-input")) {
                if (!(node instanceof TextField field) || field.getText().isEmpty()) continue;
                var ui = rendered.get(field);
                if (ui == null || !ui.type().equals("Input") || !name.equals(ui.props().string("name"))) continue;
                boolean masked = field instanceof PasswordField
                        || field.getSkin() != null && field.getSkin().getClass().getSimpleName().equals("PrefixSkin");
                if (!masked) {
                    fail(PASSWORD, "Input " + FuzzStep.quote(name) + " shows " + FuzzStep.quote(field.getText())
                            + " unmasked while its type could still be password: " + FuzzStep.quote(text.substring(input.start())));
                    return;
                }
            }
        }

        /**
         * Whether a component key can belong to the statement holding the given offset. A key names
         * each statement on its path ("root#root.children[ref1]#f3.buttons..."). A button from data, as
         * in @Each(..., Button(it.name, ...)), can show the text of a truncated literal elsewhere.
         */
        static boolean renderedFrom(String key, String text, int offset) {
            if (key == null) return true;
            var statement = FuzzSource.statements(text).stream().filter(s -> s.start() <= offset && offset < s.end()).findFirst();
            if (statement.isEmpty()) return true;
            for (String segment : key.split("#"))
                if (segment.split("[.\\[]", 2)[0].equals(statement.get().name())) return true;
            return false;
        }

        /** How many calls of a type have the given first string argument, finished or not. */
        static int callsNamed(String text, String type, String label) {
            var m = java.util.regex.Pattern.compile(type + "\\(\\s*(\"(?:[^\"\\\\]|\\\\.)*\"?)").matcher(text);
            int count = 0;
            while (m.find()) if (label.equals(FuzzSource.stringArg(m.group(1)))) count++;
            return count;
        }

        void onAction(ActionEvent event) {
            if (view.isStreaming()) {
                fail(ACTION, "action " + event.type() + " fired while streaming");
                return;
            }
            String text = view.getText();
            // A complete button can share its label with a truncated one: only a unique label identifies the call.
            if (clickedLabel != null && callsNamed(text, "Button", clickedLabel) == 1) {
                for (var call : FuzzSource.openCalls(text)) {
                    // An action followed by another argument is complete: only a later argument such as the variant was cut.
                    boolean actionComplete = call.args().size() > 2 && (call.args().get(1).strip().startsWith("@")
                            || call.args().get(1).strip().startsWith("Action("));
                    if (call.type().equals("Button") && !actionComplete && clickedLabel.equals(FuzzSource.stringArg(call.args().get(0)))
                            && renderedFrom(clickedKey, text, call.start())) {
                        fail(ACTION, "button " + FuzzStep.quote(clickedLabel) + " fired " + event.type()
                                + " although its call is unterminated: " + FuzzStep.quote(text.substring(call.start())));
                        return;
                    }
                }
            }
            var strings = new ArrayList<Object>(List.of(event.humanFriendlyMessage(), event.params()));
            checkStrings(strings, "action " + event.type() + " carried a truncated string");
            if (event.type().equals("open_url") && event.params().get("url") instanceof String url
                    && FuzzSource.completeLiterals(text).stream().noneMatch(l -> l.trim().equals(url))
                    && FuzzSource.openLiteral(text) != null)
                fail(ACTION, "opened " + url + ", which is not a complete literal");
        }

        private static final Set<String> RENDERER_MESSAGES = Set.of("Save Changes");

        void checkStrings(List<Object> values, String message) {
            String text = view.getText();
            String open = FuzzSource.openLiteral(text);
            if (open == null || open.isBlank()) return;
            var complete = FuzzSource.completeLiterals(text);
            var found = new ArrayList<String>();
            collectStrings(values, found);
            for (String s : found) {
                // A message the renderer writes itself, such as EditableTable's "Save Changes", holds no
                // literal from the source, even when it happens to end with the open one, as with "s.
                if (RENDERER_MESSAGES.contains(s)) continue;
                if ((s.equals(open) || s.endsWith(open) || s.trim().equals(open.trim())) && !complete.contains(s)) {
                    fail(ACTION, message + ": " + FuzzStep.quote(s));
                    return;
                }
            }
        }

        static void collectStrings(Object value, List<String> out) {
            if (value instanceof String s) out.add(s);
            else if (value instanceof Map<?, ?> m) m.values().forEach(v -> collectStrings(v, out));
            else if (value instanceof Collection<?> c) c.forEach(v -> collectStrings(v, out));
        }

        // ── Invariant 4: the finished tree equals a fresh render ───────────────

        void compareFresh() {
            // The user leaves the field: a focused editor's uncommitted text commits or is dropped,
            // and a value deferred for it applies. Each modal is its own window with its own focus
            // owner, so the user leaves the field there too.
            for (var root : roots()) root.requestFocus();
            drain();
            view.flush();
            drain();
            view.flush();
            var state = view.getState();
            String text = view.getText();
            var fresh = new OpenUIView(lib.library(), lib.registry(new WeakHashMap<>()));
            var freshStage = new Stage();
            try {
                freshStage.setScene(new Scene(fresh, 820, 760));
                freshStage.show();
                fresh.setToolProvider((tool, args) -> CompletableFuture.completedFuture(response(tool, args)));
                fresh.setDark(view.getTheme().dark());
                // finish() must converge to what setText() of the whole program renders.
                fresh.setText(text);
                fresh.flush();
                fresh.setState(state);
                for (int i = 0; i < 3; i++) {
                    drain();
                    fresh.flush();
                }
                for (int round = 0; round < 12 && align(roots(stage, view), roots(freshStage, fresh)); round++) {
                    fresh.flush();
                    drain();
                    fresh.flush();
                }
                var expected = stacked(capture(roots(freshStage, fresh)));
                var actual = stacked(capture(roots(stage, view)));
                if (!expected.equals(actual)) {
                    fail(TREE, "finished tree differs from a fresh render of the final program with the same state\n"
                            + firstDifference(actual, expected, "") + "\nstate: " + state);
                } else if (!fresh.getState().equals(state)) {
                    fail(TREE, "a fresh render with the same state reports a different state\nactual: " + state
                            + "\nfresh:  " + fresh.getState());
                }
            } finally {
                fresh.reset();
                fresh.flush();
                closeWindows(freshStage);
            }
        }

        /** Copies tab and accordion choices to the fresh tree, one at a time. True if it changed something. */
        static boolean align(List<Parent> from, List<Parent> to) {
            for (String[] kind : new String[][]{{".openui-tab-trigger", "openui-tab-trigger-active"},
                    {".openui-accordion-trigger", "openui-accordion-trigger-open"}}) {
                var a = triggers(from, kind[0]);
                var b = triggers(to, kind[0]);
                for (int i = 0; i < Math.min(a.size(), b.size()); i++) {
                    boolean on = a.get(i).getStyleClass().contains(kind[1]);
                    if (on != b.get(i).getStyleClass().contains(kind[1])
                            && (on || kind[0].contains("accordion"))) {
                        b.get(i).executeAccessibleAction(AccessibleAction.FIRE);
                        return true;
                    }
                }
            }
            return false;
        }

        static List<Node> triggers(List<Parent> roots, String selector) {
            var result = new ArrayList<Node>();
            for (var root : roots) for (var node : root.lookupAll(selector)) if (shown(node)) result.add(node);
            return result;
        }

        record Tree(String kind, String text, Object value, List<Tree> children) {
            @Override public String toString() {
                return kind + (text == null ? "" : " " + FuzzStep.quote(text)) + (value == null ? "" : " =" + value);
            }
        }

        static List<Tree> capture(List<Parent> roots) {
            var result = new ArrayList<Tree>();
            for (var root : roots) {
                root.applyCss();
                root.layout();
                result.add(capture(root));
            }
            return result;
        }

        /**
         * The view, then its open modal windows in a fixed order. Windows stack in the order they
         * opened, and the fresh view opens them in its own order: modals that the program's
         * defaults open come first, and those the copied state opens come later. So two open
         * modals may stack differently from the streamed view, with the same content.
         */
        static List<Tree> stacked(List<Tree> roots) {
            var windows = new ArrayList<>(roots.subList(1, roots.size()));
            windows.sort(Comparator.comparing(Execution::deep));
            var result = new ArrayList<Tree>(List.of(roots.get(0)));
            result.addAll(windows);
            return result;
        }

        static String deep(Tree tree) {
            var out = new StringBuilder(tree.toString()).append('[');
            for (var child : tree.children()) out.append(deep(child)).append(',');
            return out.append(']').toString();
        }

        static Tree capture(Node node) {
            String text = node instanceof Labeled l ? l.getText() : node instanceof TextInputControl t ? t.getText()
                    : node instanceof javafx.scene.text.Text t ? t.getText() : null;
            Object value = node instanceof ComboBoxBase<?> c ? String.valueOf(c.getValue())
                    : node instanceof CheckBox c ? (Object) c.isSelected()
                    : node instanceof ToggleButton t ? (Object) t.isSelected()
                    : node instanceof Slider slider ? (Object) slider.getValue() : null;
            var children = new ArrayList<Tree>();
            if (node instanceof ScrollPane scroll && scroll.getContent() != null) children.add(capture(scroll.getContent()));
            else if (node instanceof Parent parent && !(node instanceof Control) && !(node instanceof Chart)
                    && !node.getStyleClass().contains("openui-drafting-overlay")) {
                var nodes = new ArrayList<>(parent.getChildrenUnmodifiable());
                // A grid places children by constraint; their list order is not visible.
                if (parent instanceof javafx.scene.layout.GridPane) nodes.sort(Comparator
                        .comparing((Node n) -> Objects.requireNonNullElse(javafx.scene.layout.GridPane.getRowIndex(n), 0))
                        .thenComparing(n -> Objects.requireNonNullElse(javafx.scene.layout.GridPane.getColumnIndex(n), 0)));
                for (var child : nodes) {
                    // A validation message comes from the user leaving or committing a field, not from state.
                    if (child.isVisible() && !(child instanceof Canvas)
                            && !child.getStyleClass().contains("openui-form-error-row")) children.add(capture(child));
                }
            }
            return new Tree(node.getClass().getName().replaceAll(".*[.$]", ""), text, value, children);
        }

        static String firstDifference(List<Tree> actual, List<Tree> expected, String path) {
            for (int i = 0; i < Math.max(actual.size(), expected.size()); i++) {
                if (i >= actual.size()) return path + "/" + i + ": missing " + expected.get(i);
                if (i >= expected.size()) return path + "/" + i + ": extra " + actual.get(i);
                var a = actual.get(i);
                var e = expected.get(i);
                if (!a.kind.equals(e.kind) || !Objects.equals(a.text, e.text) || !Objects.equals(a.value, e.value))
                    return path + "/" + i + ": streamed " + a + " but fresh " + e;
                if (!a.children.equals(e.children)) return firstDifference(a.children, e.children, path + "/" + i + " " + a.kind);
            }
            return path + ": equal";
        }

        // ── Targets ────────────────────────────────────────────────────────────

        List<Parent> roots() { return roots(stage, view); }

        static List<Parent> roots(Stage stage, Parent view) {
            var roots = new ArrayList<Parent>(List.of(view));
            for (var window : Window.getWindows()) {
                if (window != stage && window.isShowing() && ownedBy(window, stage) && window.getScene() != null)
                    roots.add(window.getScene().getRoot());
            }
            return roots;
        }

        static boolean ownedBy(Window window, Stage stage) {
            Window w = window;
            while (w instanceof Stage s && s.getOwner() != null) {
                if (s.getOwner() == stage) return true;
                w = s.getOwner();
            }
            return false;
        }

        /**
         * Entrance fades, chart transitions and caret blinks started during a case never finish
         * while the timer is paused, and each one keeps its view alive. Over a long run they
         * exhausted the heap, so every animation still registered with the timer is stopped.
         */
        static void stopAnimations(Object timer) {
            try {
                var field = com.sun.scenario.animation.AbstractPrimaryTimer.class.getDeclaredField("receivers");
                field.setAccessible(true);
                for (Object receiver : ((Object[]) field.get(timer)).clone()) {
                    if (receiver == null || receiver.getClass().getEnclosingClass() != javafx.animation.Animation.class) continue;
                    var outer = receiver.getClass().getDeclaredField("this$0");
                    outer.setAccessible(true);
                    ((javafx.animation.Animation) outer.get(receiver)).stop();
                }
            } catch (ReflectiveOperationException | RuntimeException error) {
                throw new IllegalStateException("cannot stop animations between fuzz cases", error);
            }
        }

        static void closeWindows(Stage stage) {
            for (var window : List.copyOf(Window.getWindows()))
                if (window != stage && ownedBy(window, stage)) window.hide();
            stage.close();
        }

        List<Node> lookupAll(String selector) {
            var result = new ArrayList<Node>();
            for (var root : roots()) result.addAll(root.lookupAll(selector));
            return result;
        }

        <T> List<T> nodes(String selector, Class<T> type) {
            var result = new ArrayList<T>();
            for (var node : lookupAll(selector))
                if (type.isInstance(node) && shown(node) && !node.isDisabled() && !result.contains(node))
                    result.add(type.cast(node));
            return result;
        }

        List<TextInputControl> textInputs() {
            var result = nodes(".text-input", TextInputControl.class);
            result.removeIf(t -> !t.isEditable());
            return result;
        }

        List<Button> buttons() {
            var result = nodes(".button", Button.class);
            result.removeIf(b -> b.getStyleClass().contains("openui-tab-trigger"));
            return result;
        }

        List<Node> toggles() {
            var result = new ArrayList<Node>();
            for (String s : List.of(".check-box", ".radio-button", ".openui-switch-track", ".openui-chip", ".openui-option-card"))
                result.addAll(nodes(s, Node.class));
            return result;
        }

        List<Node> focusable() {
            var result = new ArrayList<Node>(textInputs());
            result.addAll(nodes(".combo-box-base", Node.class));
            result.addAll(nodes(".slider", Node.class));
            return result;
        }

        static <T> T pick(List<T> list, int target) {
            return list.isEmpty() ? null : list.get(Math.floorMod(target, list.size()));
        }

        // ── Helpers ────────────────────────────────────────────────────────────

        static void drain() {
            var key = new Object();
            Platform.runLater(() -> Platform.exitNestedEventLoop(key, null));
            Platform.enterNestedEventLoop(key);
        }

        static boolean shown(Node node) {
            for (Node n = node; n != null; n = n.getParent()) if (!n.isVisible()) return false;
            return true;
        }

        static boolean attached(Node node) {
            return node.getScene() != null && node.getScene().getWindow() != null && node.getScene().getWindow().isShowing();
        }

        static String describe(Node node) {
            String text = node instanceof TextInputControl t ? " " + FuzzStep.quote(t.getText())
                    : node instanceof Labeled l ? " " + FuzzStep.quote(l.getText()) : "";
            return node.getClass().getSimpleName() + node.getStyleClass() + text;
        }

        static String trace(Throwable error) {
            var out = new StringBuilder(error.toString());
            var frames = error.getStackTrace();
            for (int i = 0; i < Math.min(12, frames.length); i++) out.append("\n    at ").append(frames[i]);
            if (error.getCause() != null) out.append("\nCaused by: ").append(trace(error.getCause()));
            return out.toString();
        }

        /** Leaf paths that differ: $variables, form fields and standalone fields. */
        static List<List<String>> changes(Map<String, Object> before, Map<String, Object> after) {
            var result = new ArrayList<List<String>>();
            for (var entry : after.entrySet()) {
                String key = entry.getKey();
                Object now = entry.getValue(), then = before.get(key);
                if (same(now, then)) continue;
                if (!key.startsWith("$") && now instanceof Map<?, ?> form && !form.containsKey("value")) {
                    var old = then instanceof Map<?, ?> m ? m : Map.of();
                    for (var field : form.entrySet())
                        if (!same(field.getValue(), old.get(field.getKey()))) result.add(List.of(key, (String) field.getKey()));
                } else result.add(List.of(key));
            }
            return result;
        }

        static Object at(Map<String, Object> state, List<String> path) {
            Object value = state;
            for (String part : path) {
                if (!(value instanceof Map<?, ?> map)) return null;
                value = map.get(part);
            }
            return value;
        }

        static boolean same(Object a, Object b) { return Objects.equals(normal(a), normal(b)); }

        /**
         * The user's value survives in actual. Items that streamed in after the edit, such as a
         * new checkbox or the rest of a table row, may extend it.
         */
        static boolean covers(Object actual, Object expected) {
            if (actual instanceof Map<?, ?> a && expected instanceof Map<?, ?> e) {
                for (var entry : e.entrySet()) {
                    if (a.containsKey(entry.getKey()) ? covers(a.get(entry.getKey()), entry.getValue())
                            : renamed(a, e, (String) entry.getKey(), entry.getValue())) continue;
                    return false;
                }
                return true;
            }
            if (actual instanceof List<?> a && expected instanceof List<?> e && a.size() >= e.size()
                    && e.stream().anyMatch(x -> x instanceof Map || x instanceof List)) {
                for (int i = 0; i < e.size(); i++) if (!covers(a.get(i), e.get(i))) return false;
                return true;
            }
            if (actual instanceof List<?> a && expected instanceof List<?> e && a.size() == e.size()) {
                for (int i = 0; i < e.size(); i++) if (!covers(a.get(i), e.get(i))) return false;
                return true;
            }
            // A blank cell of a row that was still streaming is a placeholder, not user input.
            if (expected == null || "".equals(expected)) return true;
            return same(actual, expected);
        }

        /**
         * A choice toggled while its value literal was still streaming keeps its state under the
         * completed value: "" or "v" becomes "v1".
         */
        static boolean renamed(Map<?, ?> actual, Map<?, ?> expected, String key, Object value) {
            for (var entry : actual.entrySet()) {
                String name = String.valueOf(entry.getKey());
                if (name.startsWith(key) && !expected.containsKey(name) && covers(entry.getValue(), value)) return true;
            }
            return false;
        }

        static Object normal(Object value) {
            if (value instanceof Number n) return n.doubleValue();
            if (value instanceof Map<?, ?> m) {
                var result = new TreeMap<String, Object>();
                m.forEach((k, v) -> result.put(String.valueOf(k), normal(v)));
                return result;
            }
            if (value instanceof List<?> l) return l.stream().map(FuzzRunner.Execution::normal).toList();
            return value;
        }

        static boolean deepContains(Object value, String text) {
            if (text == null) return false;
            if (value instanceof String s) return s.equals(text);
            // A number cell holds the parsed form of the typed text.
            if (value instanceof Number n) {
                try { return Double.parseDouble(text.strip()) == n.doubleValue(); } catch (NumberFormatException e) { return false; }
            }
            if (value instanceof Map<?, ?> m) return m.values().stream().anyMatch(v -> deepContains(v, text));
            if (value instanceof Collection<?> c) return c.stream().anyMatch(v -> deepContains(v, text));
            return false;
        }
    }
}
