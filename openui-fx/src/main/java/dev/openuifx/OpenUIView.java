package dev.openuifx;

import com.openui.lang.Library;
import com.openui.lang.ParseResult;
import com.openui.lang.OpenUIError;
import com.openui.lang.OpenUIErrorCode;
import dev.openuifx.adapter.Diagnostics;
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
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * A JavaFX node that renders streaming OpenUI Lang as native controls.
 *
 * <pre>{@code
 * OpenUIView view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
 * stage.setScene(new Scene(view, 640, 480));
 * stage.show();
 * model.stream(StandardLibrary.prompt(), request, view::push, view::finish);
 * }</pre>
 *
 * <p>Create and configure the view on the JavaFX application thread. {@link #push},
 * {@link #finish}, {@link #setText}, {@link #applyPatch}, {@link #reset} and
 * {@link #setState} may be called from any thread. They take effect in the order they were
 * called, on the next pulse. Read properties and receive callbacks on the JavaFX thread.
 *
 * <p>The view is a {@code VBox}. Put it in a {@code ScrollPane} with
 * {@code setFitToWidth(true)} for long replies.
 */
public final class OpenUIView extends VBox {
    /** Whether a message is streaming. */
    private final ReadOnlyBooleanWrapper streaming = new ReadOnlyBooleanWrapper(this, "streaming");
    private final ObservableList<OpenUIError> diagnostics = FXCollections.observableArrayList();
    /** Diagnostics for the finished message. */
    private final ReadOnlyListWrapper<OpenUIError> errors = new ReadOnlyListWrapper<>(this, "errors",
            FXCollections.unmodifiableObservableList(diagnostics));
    private final ObservableList<String> references = FXCollections.observableArrayList();
    /** Names used but never defined. */
    private final ReadOnlyListWrapper<String> unresolved = new ReadOnlyListWrapper<>(this, "unresolvedReferences",
            FXCollections.unmodifiableObservableList(references));
    private final ObservableList<String> cycleMembers = FXCollections.observableArrayList();
    /** Names that cannot resolve because they reach themselves. */
    private final ReadOnlyListWrapper<String> cyclic = new ReadOnlyListWrapper<>(this, "cyclicReferences",
            FXCollections.unmodifiableObservableList(cycleMembers));
    /** Whether the rendered tree shows something. */
    private final ReadOnlyBooleanWrapper renderable = new ReadOnlyBooleanWrapper(this, "content");
    /** Whether the program is cut off. */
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
    private Node mountedRoot;
    private final Library library;
    // A null value is a name whose notice the host suppressed.
    private final Map<String, Node> unknown = new LinkedHashMap<>();
    private Function<String, Node> unknownRenderer;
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

    /**
     * Creates a view from a library spec in JSON.
     *
     * @param librarySpecJson a spec such as {@code StandardLibrary.spec()}
     * @param registry        the renderers, such as {@code StandardComponents.createRegistry()}
     */
    public OpenUIView(String librarySpecJson, ComponentRegistry registry) {
        this(Program.library(Objects.requireNonNull(librarySpecJson,
                "librarySpecJson is null. Pass StandardLibrary.spec(), or use StandardLibrary.load().")), registry);
    }

    /**
     * Creates a view of the standard library with the standard components, for FXML and other
     * tools that need a no-argument constructor. Same as {@code StandardComponents.createView()}.
     * The components come from {@code openui-fx-components}, found on the class path when the view
     * is created; the core module does not depend on it. Call it on the JavaFX application thread.
     *
     * <pre>{@code
     * <?import dev.openuifx.OpenUIView?>
     * <OpenUIView fx:id="view" VBox.vgrow="ALWAYS"/>
     * }</pre>
     *
     * For your own library or renderers, use {@link #OpenUIView(Library, ComponentRegistry)}, from
     * FXML through a controller factory or {@code fx:factory}.
     *
     * @throws IllegalStateException if {@code openui-fx-components} is not on the class path
     */
    public OpenUIView() { this(StandardLibrary.load(), standardRegistry()); }

    private static final String STANDARD_COMPONENTS = "dev.openuifx.components.StandardComponents";

    /** {@code StandardComponents.createRegistry()}, looked up by name so the core stays independent of it. */
    private static ComponentRegistry standardRegistry() {
        var loaders = new LinkedHashSet<ClassLoader>();
        loaders.add(OpenUIView.class.getClassLoader());
        if (Thread.currentThread().getContextClassLoader() != null) loaders.add(Thread.currentThread().getContextClassLoader());
        for (ClassLoader loader : loaders) {
            Class<?> type;
            try {
                type = Class.forName(STANDARD_COMPONENTS, true, loader);
            } catch (ClassNotFoundException missing) {
                continue;
            }
            try {
                return (ComponentRegistry) type.getMethod("createRegistry").invoke(null);
            } catch (ReflectiveOperationException | ClassCastException broken) {
                throw new IllegalStateException("Could not create the standard components from " + STANDARD_COMPONENTS, broken);
            }
        }
        throw new IllegalStateException("new OpenUIView() renders with the standard components, and "
                + STANDARD_COMPONENTS + " is not on the class path. Add the openui-fx-components dependency, "
                + "or use new OpenUIView(library, registry) with your own ComponentRegistry.");
    }

    /**
     * Creates a view. Call it on the JavaFX application thread.
     *
     * @param library  the parser library, such as {@code StandardLibrary.load()} or {@code spec.library()}
     * @param registry the renderers, such as {@code StandardComponents.createRegistry()}
     * @throws NullPointerException if either argument is null, with a message that names the fix
     */
    public OpenUIView(Library library, ComponentRegistry registry) {
        Objects.requireNonNull(library, "library is null. Pass StandardLibrary.load() or spec.library().");
        Objects.requireNonNull(registry, "registry is null. Pass StandardComponents.createRegistry() "
                + "from openui-fx-components, or a ComponentRegistry with your own renderers.");
        this.library = library;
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

    /**
     * Appends model output to the current message, or starts a new one after {@link #finish}.
     * Call it from any thread. Chunks that arrive before the next pulse are parsed together.
     *
     * @param delta the next piece of text; may be empty
     */
    public void push(String delta) {
        synchronized (lock) {
            deltas.append(Objects.requireNonNull(delta));
            hasDelta = true;
            schedule();
        }
    }

    /**
     * Replaces the program with complete text, keeping user edits. Use {@link #reset} first
     * for an unrelated message. Call it from any thread.
     *
     * @param full the whole program
     */
    public void setText(String full) {
        Objects.requireNonNull(full);
        submit(() -> session.set(full));
    }
    /**
     * Ends the current message. Errors and queries become final, and actions may run.
     * Call it from any thread.
     */
    public void finish() { submit(session::finish); }
    /**
     * Clears the message, its state and any queued input. Call it from any thread.
     */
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
    /**
     * Merges an edit into the program, such as a redefined statement. During a stream, patches
     * wait and merge in order at {@link #finish}. {@link #reset} or {@link #setText} discards
     * waiting patches. Call it from any thread.
     *
     * @param patch OpenUI Lang statements
     */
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
        try {
            Platform.runLater(() -> {
                synchronized (lock) { if (scheduled) pulse.start(); }
            });
        } catch (IllegalStateException notStarted) {
            scheduled = false;
            throw new IllegalStateException("The JavaFX toolkit is not running, so the view cannot render. "
                    + "Create and feed the view from Application.start, or call Platform.startup first "
                    + "(in tests, once per JVM).", notStarted);
        }
    }

    /**
     * Applies queued input and renders now, instead of on the next pulse. Use it in tests and
     * before taking a snapshot.
     *
     * @throws IllegalStateException if called off the JavaFX application thread
     */
    public void flush() {
        if (!Platform.isFxApplicationThread()) throw new IllegalStateException(
                "flush() must run on the JavaFX application thread, but was called on \""
                + Thread.currentThread().getName() + "\". Wrap it in Platform.runLater(...). "
                + "push, finish, setText, applyPatch and reset work from any thread.");
        pulse.stop();
        List<Runnable> work;
        synchronized (lock) {
            if (!scheduled) return;
            scheduled = false;
            collectDeltas();
            work = List.copyOf(commands);
            commands.clear();
        }
        // Generated content never makes flush throw (§10): the session reports what fails.
        work.forEach(session::apply);
        Node root = session.render();
        boolean edited = session.takeEdit();
        var problems = Diagnostics.readable(library, session.errors());
        if (root != mountedRoot) {
            if (mountedRoot != null) getChildren().remove(mountedRoot);
            if (root != null) getChildren().add(0, root);
            mountedRoot = root;
        }
        showUnplacedUnknowns(problems);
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
        if (!stateListeners.isEmpty()) publishState(edited);
    }

    /**
     * The parser drops out-of-catalog calls. With an unknown-component renderer, the session
     * shows a notice where a slot held one, and a name with no such place gets its notice below the tree.
     */
    private void showUnplacedUnknowns(List<OpenUIError> problems) {
        var missing = new LinkedHashSet<String>();
        for (var problem : unknownRenderer == null ? List.<OpenUIError>of() : problems) {
            if (problem.getCode() == OpenUIErrorCode.UnknownComponent && problem.getComponent() != null
                    && !session.placedUnknown().contains(problem.getComponent())) {
                missing.add(problem.getComponent());
            }
        }
        unknown.entrySet().removeIf(entry -> {
            if (missing.contains(entry.getKey())) return false;
            getChildren().remove(entry.getValue());
            return true;
        });
        for (String type : missing) {
            if (unknown.containsKey(type)) continue;
            Node notice = unknownRenderer.apply(type);
            if (notice != null) getChildren().add(notice);
            unknown.put(type, notice);
        }
    }

    /** Tells state listeners about a frame with component or action writes. */
    private void publishState(boolean edited) {
        var snapshot = StreamingEdits.snapshot(session);
        boolean notify = edited && !snapshot.equals(lastState);
        lastState = snapshot;
        if (!notify) return;
        var previous = publishingState;
        publishingState = snapshot;
        try {
            for (var callback : List.copyOf(stateListeners)) callback.accept(snapshot);
        } finally {
            publishingState = previous;
        }
    }

    /**
     * Tells whether a message is streaming.
     *
     * @return {@code true} between the first {@link #push} and {@link #finish}
     */
    public boolean isStreaming() { return streaming.get(); }
    /**
     * Streaming state, updated after the frame that changes it has rendered.
     *
     * @return the property
     */
    public ReadOnlyBooleanProperty streamingProperty() { return streaming.getReadOnlyProperty(); }
    /**
     * Returns a repair request for the model, in the upstream renderer's format, for the last
     * rendered frame. Send it back for a bounded retry. The view never retries by itself.
     *
     * @return the message, or an empty string while streaming or when nothing needs repair
     */
    public String correctionMessage() {
        if (isStreaming()) return "";
        var lines = new StringJoiner("\n\n", "Fix these errors:\n\n", "").setEmptyValue("");
        for (var error : getErrors()) {
            String id = error.getStatementId();
            String message = error.getMessage();
            String hint = error.getHint();
            // An unknown component's message already lists the available components, and its
            // hint repeats the list. Send the list once.
            boolean repeated = hint == null || hint.isEmpty() || message.contains(hint);
            lines.add("[" + error.getSource().getWire() + "] "
                    + (id == null || id.isEmpty() ? "" : "\"" + id + "\": ")
                    + message
                    + (repeated ? "" : "\nHint: " + hint));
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

    /**
     * Returns provisional diagnostics for the text streamed so far.
     *
     * @return a snapshot, empty outside a stream
     */
    public List<OpenUIError> getStreamingErrors() { return Diagnostics.readable(library, session.streamingErrors()); }

    /**
     * Returns diagnostics for the finished message: parse, evaluation, render, tool and action errors.
     *
     * @return a read-only list, empty while streaming
     */
    public ObservableList<OpenUIError> getErrors() { return errors.get(); }
    /**
     * Diagnostics for the finished message.
     *
     * @return the property
     * @see #getErrors()
     */
    public ReadOnlyListProperty<OpenUIError> errorsProperty() { return errors.getReadOnlyProperty(); }
    /**
     * Sorted names that are unresolved where the program uses them (§2.3): names it never
     * defines, such as {@code missing} in {@code root = Stack([missing])}, and a reference that
     * closes a cycle, such as {@code a} in {@code root = Stack([a])}, {@code a = Card([b])} and
     * {@code b = Card([a])}. While streaming this includes forward references to statements
     * that have not arrived yet. {@link #getCyclicReferences()} tells the two kinds apart.
     *
     * @return a read-only sorted list
     */
    public ObservableList<String> getUnresolvedReferences() { return unresolved.get(); }
    /**
     * Names used but never defined.
     *
     * @return the property
     * @see #getUnresolvedReferences()
     */
    public ReadOnlyListProperty<String> unresolvedReferencesProperty() { return unresolved.getReadOnlyProperty(); }
    /**
     * Sorted names of the statements on a reference cycle, such as {@code a} and {@code b} in
     * {@code a = Stack([b])} and {@code b = Stack([a])}. This is an additional view: the name
     * whose reference closes the cycle is also in {@link #getUnresolvedReferences()}, and, as
     * §2.3 says, a cycle adds nothing to {@link #getErrors()}. Empty while streaming.
     *
     * @return a read-only sorted list
     */
    public ObservableList<String> getCyclicReferences() { return cyclic.get(); }
    /**
     * Names that cannot resolve because they reach themselves.
     *
     * @return the property
     * @see #getCyclicReferences()
     */
    public ReadOnlyListProperty<String> cyclicReferencesProperty() { return cyclic.getReadOnlyProperty(); }
    /**
     * True when the rendered tree shows something: text, data, an action, or a component
     * that needs no arguments. False for no program, a program with no entry, and a tree
     * of containers whose children all failed to resolve. Layout options and closed
     * modals do not count as content.
     *
     * @return {@code true} if the last frame shows content
     */
    public boolean hasContent() { return renderable.get(); }
    /**
     * Whether the rendered tree shows something.
     *
     * @return the property
     * @see #hasContent()
     */
    public ReadOnlyBooleanProperty contentProperty() { return renderable.getReadOnlyProperty(); }
    /**
     * Tells whether the program is cut off, such as an unclosed call or string.
     *
     * @return {@code true} if the parser reports it incomplete
     */
    public boolean isIncomplete() { return incomplete.get(); }
    /**
     * Whether the program is cut off.
     *
     * @return the property
     * @see #isIncomplete()
     */
    public ReadOnlyBooleanProperty incompleteProperty() { return incomplete.getReadOnlyProperty(); }
    /**
     * Returns the latest parser output.
     *
     * @return the parse result, or {@code null} before the first parse or after a reset
     */
    public ParseResult getParseResult() { return session.result(); }

    /**
     * Receives each newly displayed parse result once, after it has rendered. Like lang-core's
     * renderer runtime, which commits only while mounted, delivery waits while the view's
     * window is not showing; the latest result is delivered when it shows. Results in between
     * are skipped. A host that never shows the view reads {@link #getParseResult()} after
     * {@link #flush()} instead.
     *
     * @param callback the listener, or {@code null} to remove it
     */
    public void setParseResultListener(Consumer<ParseResult> callback) { parseListener = callback; }

    /**
     * Receives the state after each frame with component or action writes. Restores through
     * {@link #setState} and declared defaults do not count.
     *
     * @param callback the listener, or {@code null} to remove it
     */
    public void setEditListener(Consumer<Map<String, Object>> callback) {
        editListener = callback;
        deliveredEdit = session.editRevision();
    }

    /**
     * Returns the program text received so far.
     *
     * @return the text
     */
    public String getText() { return session.text(); }
    /**
     * Returns a snapshot of state: {@code $variables} with their prefix, and named forms. Read it
     * after pending edits have rendered.
     *
     * @return an immutable JSON-compatible map
     */
    public Map<String, Object> getState() { return StreamingEdits.snapshot(session); }
    /**
     * Queue a top-level merge of restored JSON values. Use getState() keys, including
     * the $ prefix. A named form replaces its entire object. May be called on any thread.
     * During streaming, synchronously echoing a listener snapshot without intervening
     * submissions leaves provisional defaults pristine.
     *
     * @param values entries to restore, keyed as in {@link #getState()}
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

    /**
     * Receives an immutable snapshot on the FX thread when an edit or an action changes state
     * in a frame. Defaults and restores are silent.
     *
     * @param callback the listener
     */
    public void addStateListener(Consumer<Map<String, Object>> callback) {
        Objects.requireNonNull(callback);
        if (stateListeners.isEmpty()) lastState = getState();
        stateListeners.add(callback);
    }

    /**
     * Removes a state listener.
     *
     * @param callback the listener to remove
     */
    public void removeStateListener(Consumer<Map<String, Object>> callback) {
        stateListeners.remove(callback);
        if (stateListeners.isEmpty()) lastState = Map.of();
    }

    /**
     * Returns the data and loading status of each query.
     *
     * @return a JSON-compatible snapshot keyed by query statement
     */
    public Map<String, Object> getQueryStatus() { return session.status(); }
    /**
     * Returns the current theme.
     *
     * @return the theme, {@link Themes#LIGHT} by default
     */
    public Theme getTheme() { return theme; }
    /**
     * Switches between the built-in Graphite and Paper themes, replacing any custom theme.
     *
     * @param dark {@code true} for Graphite
     */
    public void setDark(boolean dark) { setTheme(dark ? Themes.DARK : Themes.LIGHT); }
    /**
     * Applies a theme and re-renders. Call it on the JavaFX thread.
     *
     * @param next a built-in or custom theme
     */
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

    /**
     * Holds space while streaming for children that wait on statements the stream has not defined yet.
     * A vertical {@code Stack} or {@code Card} then shows a quiet, non-interactive block where each such
     * child will render, so content that arrives later does not push its siblings down. Off by default:
     * spec §4 rule 5 leaves unresolved references out, with no hole or skeleton. The blocks leave when
     * their content renders or the stream finishes. Set it before pushing a message.
     *
     * @param hold {@code true} to reserve the space
     * @deprecated Leave this off. Reserving space did not reduce vertical movement in the streaming benchmarks.
     */
    @Deprecated(since = "0.7.1")
    public void setHoldPendingSlots(boolean hold) {
        session.holdPendingSlots(hold);
        invalidateFrame();
    }

    /**
     * Tells whether the view holds space for children that wait on later statements.
     *
     * @return {@code true} if pending slots are enabled
     */
    public boolean isHoldPendingSlots() { return session.holdsPendingSlots(); }

    /**
     * Shows every streamed prefix as the parser closes it, instead of holding back a tail that has
     * not settled. Off by default: the view then waits for a value that would otherwise pass through
     * values the finished text never has, such as {@code 1} on the way to {@code 1 + 2}, or
     * {@code Total 6} for {@code "Total " + @Sum([1,2,3]} before its {@code )} arrives, or a total
     * over data still streaming in a later statement. Turned on, frames match the reference parser's
     * implicit closing (spec §4) exactly, except an escape or surrogate pair still arriving, so each
     * value appears as soon as any of it can, at the cost of such transient values. The finished
     * view is the same either way. Takes effect at once: the next frame shows the text read so far
     * under the new setting, with no new chunk.
     *
     * @param show {@code true} to show unsettled values
     */
    public void setShowUnsettledValues(boolean show) {
        session.showUnsettled(show);
        invalidateFrame();
    }

    /**
     * Tells whether the view shows values that have not settled while streaming.
     *
     * @return {@code true} after {@code setShowUnsettledValues(true)}
     */
    public boolean isShowUnsettledValues() { return session.showsUnsettled(); }

    /**
     * Sets the main listener for {@code @ToAssistant} and follow-up messages. Listeners added
     * with {@link #addAssistantListener} stay registered.
     *
     * @param callback the listener, or {@code null} to clear it
     * @deprecated Use {@link #addAssistantListener} and {@link #removeAssistantListener}.
     */
    @Deprecated(since = "0.7.1")
    public void setAssistantListener(AssistantListener callback) { assistant = callback; }

    /**
     * Adds a listener for {@code @ToAssistant} and follow-up messages.
     *
     * @param callback the listener
     */
    public void addAssistantListener(AssistantListener callback) { assistants.add(Objects.requireNonNull(callback)); }

    /**
     * Removes an added assistant listener.
     *
     * @param callback the listener to remove
     */
    public void removeAssistantListener(AssistantListener callback) { assistants.remove(callback); }

    /**
     * Sets the main handler for URLs from {@code @OpenUrl} and Markdown links that pass the
     * URL policy. Handlers added with {@link #addUrlOpener} stay registered.
     *
     * @param callback the handler, or {@code null} to clear it
     * @deprecated Use {@link #addUrlOpener} and {@link #removeUrlOpener}.
     */
    @Deprecated(since = "0.7.1")
    public void setUrlOpener(Consumer<String> callback) { urlOpener = callback; }

    /**
     * Adds a URL handler.
     *
     * @param callback the handler
     */
    public void addUrlOpener(Consumer<String> callback) { urlOpeners.add(Objects.requireNonNull(callback)); }

    /**
     * Removes an added URL handler.
     *
     * @param callback the handler to remove
     */
    public void removeUrlOpener(Consumer<String> callback) { urlOpeners.remove(callback); }

    /**
     * Sets what the view shows for a component the library does not define. The parser drops
     * such a call and reports an {@link OpenUIErrorCode#UnknownComponent} diagnostic in
     * {@link #getErrors()}. By default the view shows nothing for it, as spec §8.4 says. With a
     * renderer, the view shows its node in the place of the call, among its siblings, when the
     * call is an entry of a slot that takes components, such as
     * {@code Stack([Fancy("x"), TextContent("after")])}. A name with no such call, as in a ternary
     * or a single-component prop, gets one node below the rendered tree after the stream ends.
     * The renderer is called once for each node, and again only when the node's place changes;
     * return {@code null} from it to show nothing. Nodes already shown are rebuilt on the next
     * frame. Call on the JavaFX application thread.
     *
     * <pre>{@code
     * view.setUnknownComponentRenderer(OpenUIView::unknownComponentNotice); // gray notice
     * view.setUnknownComponentRenderer(name -> new Label("Not available: " + name));
     * view.setUnknownComponentRenderer(null);                               // drop (default)
     * }</pre>
     *
     * @param renderer makes the node for a component name, or {@code null} to drop unknown
     *                 components again
     */
    public void setUnknownComponentRenderer(Function<String, Node> renderer) {
        unknownRenderer = renderer;
        session.unknownRenderer(renderer);
        for (Node notice : unknown.values()) if (notice != null) getChildren().remove(notice);
        unknown.clear();
        invalidateFrame();
    }

    /**
     * A ready-made notice for an unknown component: a label reading
     * {@code Unsupported component · name}, styled {@code .openui-placeholder}. Pass
     * {@code OpenUIView::unknownComponentNotice} to {@link #setUnknownComponentRenderer} to show it.
     *
     * @param name the component name
     * @return a new label
     */
    public static Label unknownComponentNotice(String name) {
        var label = new Label("Unsupported component · " + name);
        label.getStyleClass().add("openui-placeholder");
        return label;
    }

    /**
     * Decides which URLs {@code @OpenUrl} and Markdown links may open. The default allows
     * http and https addresses with a host.
     *
     * @param policy returns {@code true} for allowed URLs
     */
    public void setUrlPolicy(Predicate<String> policy) {
        session.urlPolicy(policy);
        invalidateFrame();
    }

    /**
     * Sets the main listener for every action event. Listeners added with
     * {@link #addActionListener} stay registered.
     *
     * @param callback the listener, or {@code null} to clear it
     * @deprecated Use {@link #addActionListener} and {@link #removeActionListener}.
     */
    @Deprecated(since = "0.7.1")
    public void setActionListener(Consumer<ActionEvent> callback) { listener = callback; }

    /**
     * Adds an action listener.
     *
     * @param callback the listener
     */
    public void addActionListener(Consumer<ActionEvent> callback) { actionListeners.add(Objects.requireNonNull(callback)); }

    /**
     * Removes an added action listener.
     *
     * @param callback the listener to remove
     */
    public void removeActionListener(Consumer<ActionEvent> callback) { actionListeners.remove(callback); }

    /**
     * Handles a custom action step declared with {@code LibrarySpec.Builder.action}.
     *
     * @param name     the action name
     * @param callback receives the step's arguments, or {@code null} to remove the handler
     */
    public void setActionHandler(String name, Consumer<Map<String, Object>> callback) {
        if (callback == null) actions.remove(name);
        else actions.put(name, callback);
    }
    /**
     * Serves {@code Query} and {@code Mutation} statements. Replacing the provider clears cached results.
     *
     * @param provider the provider, or {@code null} for none
     */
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
            case "continue_conversation" -> notifyListeners(assistant, assistants, callback -> callback.onMessage(
                    event.humanFriendlyMessage(), event.params().get("context"), event.formState()));
            case "open_url" ->
                    notifyListeners(urlOpener, urlOpeners, callback -> callback.accept((String) event.params().get("url")));
            default -> {
                var handler = actions.get(event.type());
                if (handler != null) handler.accept(event.params());
            }
        }
    }
}
