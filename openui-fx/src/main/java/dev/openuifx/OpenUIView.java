package dev.openuifx;

import com.openui.lang.Library;
import com.openui.lang.ParseResult;
import com.openui.lang.OpenUIError;
import com.openui.lang.OpenUIErrorCode;
import dev.openuifx.adapter.Program;
import dev.openuifx.adapter.Session;
import dev.openuifx.adapter.StreamingEdits;
import dev.openuifx.api.*;
import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.beans.property.*;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.control.Label;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.stage.Window;
import javafx.scene.layout.VBox;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Native, pulse-paced OpenUI surface. Construct and configure on the FX thread.
 * The text operations may be called on any thread and take effect in submission order.
 */
public final class OpenUIView extends VBox {
    private final ReadOnlyBooleanWrapper streaming = new ReadOnlyBooleanWrapper(this, "streaming");
    private final ObservableList<OpenUIError> diagnostics = FXCollections.observableArrayList();
    private final ReadOnlyListWrapper<OpenUIError> errors = new ReadOnlyListWrapper<>(this, "errors",
            FXCollections.unmodifiableObservableList(diagnostics));
    private final ObservableList<String> references = FXCollections.observableArrayList();
    private final ReadOnlyListWrapper<String> unresolved = new ReadOnlyListWrapper<>(this, "unresolvedReferences",
            FXCollections.unmodifiableObservableList(references));
    private final ObservableList<String> cycleMembers = FXCollections.observableArrayList();
    private final ReadOnlyListWrapper<String> cyclic = new ReadOnlyListWrapper<>(this, "cyclicReferences",
            FXCollections.unmodifiableObservableList(cycleMembers));
    private final ReadOnlyBooleanWrapper renderable = new ReadOnlyBooleanWrapper(this, "content");
    private final ReadOnlyBooleanWrapper incomplete = new ReadOnlyBooleanWrapper(this, "incomplete");
    private final Map<String, Consumer<Map<String, Object>>> actions = new HashMap<>();
    private final Session session;
    private final ObservableValue<Boolean> showing = sceneProperty().flatMap(Scene::windowProperty)
            .flatMap(Window::showingProperty).orElse(false);
    private final List<AssistantListener> assistants = new ArrayList<>();
    private final List<Consumer<String>> urlOpeners = new ArrayList<>();
    private final List<Consumer<ActionEvent>> actionListeners = new ArrayList<>();
    private final List<Consumer<Map<String, Object>>> stateListeners = new ArrayList<>();
    private Map<String, Object> publishingState;
    private Map<String, Object> lastState = Map.of();
    private Consumer<ParseResult> parseListener;
    private ParseResult delivered;
    private Consumer<Map<String, Object>> editListener;
    private long deliveredEdit;
    private AssistantListener assistant;
    private Consumer<String> urlOpener;
    private Consumer<ActionEvent> listener;
    private Node content;
    private final Map<String, Label> unknown = new LinkedHashMap<>();
    private Theme theme = Themes.LIGHT;
    private String themeStyle = "";

    private final Object lock = new Object();
    private final List<Runnable> commands = new ArrayList<>();
    private final StringBuilder deltas = new StringBuilder();
    private boolean hasDelta;
    private boolean scheduled;
    private final AnimationTimer pulse = new AnimationTimer() {
        @Override public void handle(long now) { flush(); }
    };

    public OpenUIView(String librarySpecJson, ComponentRegistry registry) {
        this(Program.library(librarySpecJson), registry);
    }

    public OpenUIView(Library library, ComponentRegistry registry) {
        session = new Session(library, registry, this::invalidateFrame, this::emit);
        setFillWidth(true);
        getStyleClass().addAll("openui-fx", "openui-root");
        getStylesheets().add(Objects.requireNonNull(getClass().getResource("openui-fx.css")).toExternalForm());
        var components = getClass().getResource("components/openui-fx-components.css");
        if (components != null) getStylesheets().add(components.toExternalForm());
        else getStyleClass().add("openui-standalone");
        // Pause timers when the view is detached or its window is hidden.
        showing.subscribe(visible -> {
            session.polling(visible);
            if (visible) invalidateFrame();
        });
    }

    /** Begin or continue a message. A push after finish starts a fresh session. */
    public void push(String delta) {
        synchronized (lock) {
            deltas.append(Objects.requireNonNull(delta));
            hasDelta = true;
            schedule();
        }
    }

    /** Replace the complete program, preserving user edits. Use reset for an unrelated message. */
    public void setText(String full) {
        Objects.requireNonNull(full);
        submit(() -> session.set(full));
    }
    public void finish() { submit(session::finish); }
    public void reset() {
        // Discard any unapplied commands and deltas so resetting mid-burst skips obsolete parses.
        synchronized (lock) {
            deltas.setLength(0);
            hasDelta = false;
            commands.clear();
            commands.add(session::reset);
            schedule();
        }
    }
    /** During a stream, merge edits in order at finish. Reset or setText discards pending edits. */
    public void applyPatch(String patch) {
        Objects.requireNonNull(patch);
        submit(() -> session.patch(patch));
    }

    private void submit(Runnable command) {
        synchronized (lock) {
            collectDeltas();
            commands.add(command);
            schedule();
        }
    }

    private void collectDeltas() {
        // Track presence explicitly so an empty delta (e.g. an initial SSE frame) still starts a session.
        if (!hasDelta) return;
        String delta = deltas.toString();
        deltas.setLength(0);
        hasDelta = false;
        commands.add(() -> session.push(delta));
    }

    private void invalidateFrame() { synchronized (lock) { schedule(); } }

    private void schedule() {
        if (scheduled) return;
        scheduled = true;
        Platform.runLater(() -> {
            synchronized (lock) { if (scheduled) pulse.start(); }
        });
    }

    /** Apply queued input immediately on the FX thread, e.g. before taking a snapshot. */
    public void flush() {
        if (!Platform.isFxApplicationThread()) throw new IllegalStateException("flush requires the FX thread");
        pulse.stop();
        List<Runnable> work;
        synchronized (lock) {
            if (!scheduled) return;
            scheduled = false;
            collectDeltas();
            work = List.copyOf(commands);
            commands.clear();
        }
        work.forEach(Runnable::run);
        Node root = session.render();
        boolean edited = session.takeEdit();
        var problems = session.errors();
        if (root != content) {
            if (content != null) getChildren().remove(content);
            if (root != null) getChildren().add(0, root);
            content = root;
        }
        // The parser drops out-of-catalog calls. Keep their notices outside the
        // evaluated tree, so valid siblings retain both their position and focus.
        var missing = new LinkedHashSet<String>();
        for (var problem : problems) {
            if (problem.getCode() == OpenUIErrorCode.UnknownComponent && problem.getComponent() != null) {
                missing.add(problem.getComponent());
            }
        }
        unknown.entrySet().removeIf(entry -> {
            if (missing.contains(entry.getKey())) return false;
            getChildren().remove(entry.getValue());
            return true;
        });
        for (String type : missing) unknown.computeIfAbsent(type, name -> {
            var label = new Label("Unsupported component · " + name);
            label.getStyleClass().add("openui-placeholder");
            getChildren().add(label);
            return label;
        });
        if (!problems.equals(diagnostics)) diagnostics.setAll(problems);
        if (!session.unresolved().equals(references)) references.setAll(session.unresolved());
        if (!session.cyclic().equals(cycleMembers)) cycleMembers.setAll(session.cyclic());
        renderable.set(session.hasContent());
        incomplete.set(session.incomplete());
        // Notify streamingProperty observers only after scene, state, and diagnostics reflect this frame.
        streaming.set(session.streaming());
        if (session.result() == null) delivered = null;
        if (showing.getValue() && delivered != session.result()) {
            delivered = session.result();
            if (delivered != null && parseListener != null) parseListener.accept(delivered);
        }
        if (deliveredEdit != session.editRevision()) {
            deliveredEdit = session.editRevision();
            if (editListener != null) editListener.accept(getState());
        }
        if (!stateListeners.isEmpty()) {
            var snapshot = StreamingEdits.snapshot(session);
            boolean notify = edited && !snapshot.equals(lastState);
            lastState = snapshot;
            if (notify) {
                var previous = publishingState;
                publishingState = snapshot;
                try {
                    for (var callback : List.copyOf(stateListeners)) callback.accept(snapshot);
                } finally {
                    publishingState = previous;
                }
            }
        }
    }

    public boolean isStreaming() { return streaming.get(); }
    public ReadOnlyBooleanProperty streamingProperty() { return streaming.getReadOnlyProperty(); }
    /**
     * Upstream renderer's self-correction message for the last flushed frame.
     * Returns an empty string while streaming or when there is nothing to repair.
     */
    public String correctionMessage() {
        if (isStreaming()) return "";
        var lines = new StringJoiner("\n\n", "Fix these errors:\n\n", "").setEmptyValue("");
        for (var error : getErrors()) {
            String id = error.getStatementId();
            String hint = error.getHint();
            lines.add("[" + error.getSource().getWire() + "] "
                    + (id == null || id.isEmpty() ? "" : "\"" + id + "\": ")
                    + error.getMessage()
                    + (hint == null || hint.isEmpty() ? "" : "\nHint: " + hint));
        }
        // The JVM parser also exposes these conditions separately from structured errors.
        for (String name : getUnresolvedReferences()) {
            lines.add("[parser] Unresolved reference: " + name);
        }
        if (lines.length() == 0 && session.missingEntry()) {
            lines.add("[parser] No entry statement.\nHint: Return OpenUI Lang with a root = Component(...) statement.");
        } else if (isIncomplete()) lines.add("[parser] Incomplete output.");
        else if (lines.length() == 0 && !hasContent() && !getText().isEmpty()) {
            lines.add("[runtime] The root has no visible content.\nHint: Include a visible component such as TextContent in the root.");
        }
        return lines.toString();
    }

    /** FX thread only. Snapshot of provisional diagnostics, empty outside a stream. */
    public List<OpenUIError> getStreamingErrors() { return session.streamingErrors(); }

    public ObservableList<OpenUIError> getErrors() { return errors.get(); }
    public ReadOnlyListProperty<OpenUIError> errorsProperty() { return errors.getReadOnlyProperty(); }
    /**
     * Sorted names the program references but never defines, such as {@code missing} in
     * {@code root = Stack([missing])}. A defined name that cannot resolve because it reaches
     * itself is listed in {@link #getCyclicReferences()} instead. While streaming this includes
     * forward references to statements that have not arrived yet, and names in a cycle.
     */
    public ObservableList<String> getUnresolvedReferences() { return unresolved.get(); }
    public ReadOnlyListProperty<String> unresolvedReferencesProperty() { return unresolved.getReadOnlyProperty(); }
    /**
     * Sorted names that are defined but cannot resolve because they reach themselves, such as
     * {@code a} and {@code b} in {@code a = Stack([b])} and {@code b = Stack([a])}. Each cycle
     * also appears in {@link #getErrors()} as a {@code RuntimeError} that lists its path, e.g.
     * {@code Reference cycle: a → b → a}. Empty while streaming.
     */
    public ObservableList<String> getCyclicReferences() { return cyclic.get(); }
    public ReadOnlyListProperty<String> cyclicReferencesProperty() { return cyclic.getReadOnlyProperty(); }
    /**
     * True when the rendered tree shows something: text, data, an action, or a component
     * that needs no arguments. False for no program, a program with no entry, and a tree
     * of containers whose children all failed to resolve. Layout options and closed
     * modals do not count as content.
     */
    public boolean hasContent() { return renderable.get(); }
    public ReadOnlyBooleanProperty contentProperty() { return renderable.getReadOnlyProperty(); }
    /** True when the parser reports the program as incomplete, such as an unclosed call. */
    public boolean isIncomplete() { return incomplete.get(); }
    public ReadOnlyBooleanProperty incompleteProperty() { return incomplete.getReadOnlyProperty(); }
    /** Current parse result, or null before parsing or after reset. */
    public ParseResult getParseResult() { return session.result(); }

    /** Receives each newly displayed parse result once after reconciliation. Pass null to detach. */
    public void setParseResultListener(Consumer<ParseResult> callback) { parseListener = callback; }

    /** Receives component and action writes once per frame, excluding setState and declared defaults. */
    public void setEditListener(Consumer<Map<String, Object>> callback) {
        editListener = callback;
        deliveredEdit = session.editRevision();
    }

    public String getText() { return session.text(); }
    public Map<String, Object> getState() { return StreamingEdits.snapshot(session); }
    /**
     * Queue a top-level merge of restored JSON values. Use getState() keys, including
     * the $ prefix. A named form replaces its entire object. May be called on any thread.
     * During streaming, synchronously echoing a listener snapshot without intervening
     * submissions leaves provisional defaults pristine.
     */
    public void setState(Map<String, ?> values) {
        if (values.isEmpty()) return;
        // A host echoing this frame back synchronously has made no edit. Marking
        // provisional defaults as edited would freeze incomplete declarations.
        if (Platform.isFxApplicationThread() && publishingState != null && isStreaming()
                && publishingState.equals(values)) {
            synchronized (lock) {
                if (commands.isEmpty() && !hasDelta) return;
            }
        }
        submit(StreamingEdits.hostUpdate(session, values));
    }

    /** Receive immutable snapshots on the FX thread for edits and actions. Defaults and restores are silent. */
    public void addStateListener(Consumer<Map<String, Object>> callback) {
        Objects.requireNonNull(callback);
        if (stateListeners.isEmpty()) lastState = getState();
        stateListeners.add(callback);
    }

    public void removeStateListener(Consumer<Map<String, Object>> callback) {
        stateListeners.remove(callback);
        if (stateListeners.isEmpty()) lastState = Map.of();
    }

    public Map<String, Object> getQueryStatus() { return session.status(); }
    public Theme getTheme() { return theme; }
    public void setDark(boolean dark) { setTheme(dark ? Themes.DARK : Themes.LIGHT); }
    public void setTheme(Theme next) {
        theme = Objects.requireNonNull(next);
        session.theme(theme);
        String hostStyle = getStyle();
        if (hostStyle.startsWith(themeStyle)) hostStyle = hostStyle.substring(themeStyle.length());
        themeStyle = Themes.cssTokens(theme);
        setStyle(themeStyle + hostStyle);
        getStyleClass().removeAll("dark", "openui-dark");
        if (theme.dark()) getStyleClass().addAll("dark", "openui-dark");
        invalidateFrame();
    }

    /** Replace the default callback (null clears it). Added listeners remain registered. */
    public void setAssistantListener(AssistantListener callback) { assistant = callback; }
    public void addAssistantListener(AssistantListener callback) { assistants.add(Objects.requireNonNull(callback)); }
    public void removeAssistantListener(AssistantListener callback) { assistants.remove(callback); }

    /** Replace the default callback (null clears it). Added listeners remain registered. */
    public void setUrlOpener(Consumer<String> callback) { urlOpener = callback; }
    public void addUrlOpener(Consumer<String> callback) { urlOpeners.add(Objects.requireNonNull(callback)); }
    public void removeUrlOpener(Consumer<String> callback) { urlOpeners.remove(callback); }

    /** Optional predicate controlling which URLs may be opened by @OpenUrl and Markdown links (default: http/https with host). */
    public void setUrlPolicy(Predicate<String> policy) {
        session.urlPolicy(policy);
        invalidateFrame();
    }
    /** Replace the default callback (null clears it). Added listeners remain registered. */
    public void setActionListener(Consumer<ActionEvent> callback) { listener = callback; }
    public void addActionListener(Consumer<ActionEvent> callback) { actionListeners.add(Objects.requireNonNull(callback)); }
    public void removeActionListener(Consumer<ActionEvent> callback) { actionListeners.remove(callback); }

    public void setActionHandler(String name, Consumer<Map<String, Object>> callback) {
        if (callback == null) actions.remove(name);
        else actions.put(name, callback);
    }
    public void setToolProvider(ToolProvider provider) {
        session.provider(provider);
        invalidateFrame();
    }

    private static <T> void notifyListeners(T primary, List<T> added, Consumer<T> invoke) {
        var snapshot = List.copyOf(added);
        if (primary != null) invoke.accept(primary);
        snapshot.forEach(invoke);
    }

    private void emit(ActionEvent event) {
        notifyListeners(listener, actionListeners, callback -> callback.accept(event));
        switch (event.type()) {
            case "continue_conversation" -> {
                notifyListeners(assistant, assistants, callback -> callback.onMessage(
                        event.humanFriendlyMessage(), event.params().get("context"), event.formState()));
            }
            case "open_url" -> {
                notifyListeners(urlOpener, urlOpeners, callback -> callback.accept((String) event.params().get("url")));
            }
            default -> {
                var handler = actions.get(event.type());
                if (handler != null) handler.accept(event.params());
            }
        }
    }
}
