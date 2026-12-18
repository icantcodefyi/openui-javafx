package dev.openuifx.adapter;

import com.openui.lang.*;
import dev.openuifx.api.ToolProvider;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.util.Duration;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

import static dev.openuifx.adapter.Values.*;

/** All bookkeeping stays on the FX thread, including completion of already-completed futures. */
final class Tools {
    private static final class Request {
        String key;
        long version;
        boolean pending, retry, failed;
        OpenUIValue defaults;
        List<String> parents = List.of();
        double interval;
        PauseTransition timer;

        void stop() {
            if (timer != null) timer.stop();
            timer = null;
        }
    }

    private final Session session;
    private final Map<String, Request> queries = new LinkedHashMap<>();
    final Map<String, OpenUIValue> data = new HashMap<>();
    final Map<String, MutationResult> mutations = new HashMap<>();
    // What each mutation statement runs, as Session.target describes it. A change voids its result.
    private final Map<String, String> definitions = new HashMap<>();
    final Map<String, OpenUIError> errors = new LinkedHashMap<>();
    private ToolProvider provider;
    private boolean polling = true;
    private long generation;

    Tools(Session session) { this.session = session; }

    void provider(ToolProvider next) {
        if (provider == next) return;
        clear();
        provider = next;
    }

    void clear() {
        generation++;
        queries.values().forEach(Request::stop);
        queries.clear();
        mutations.clear();
        definitions.clear();
        errors.clear();
        data.clear();
    }

    void polling(boolean enabled) {
        polling = enabled;
        if (!enabled) queries.values().forEach(Request::stop);
    }

    Map<String, Object> status() {
        var loading = new ArrayList<String>();
        var refetching = new ArrayList<String>();
        Map<String, Object> snapshot = new LinkedHashMap<>();
        queries.forEach((id, q) -> {
            snapshot.put(id, unwrap(data.getOrDefault(id, q.defaults)));
            if (pending(id)) {
                loading.add(id);
                if (data.containsKey(id)) refetching.add(id);
            }
        });
        mutations.forEach((id, m) -> {
            var result = new LinkedHashMap<String, Object>();
            result.put("status", m.getStatus().getWire());
            result.put("data", unwrap(m.getData()));
            result.put("error", unwrap(m.getError()));
            snapshot.put(id, Collections.unmodifiableMap(result));
        });
        snapshot.put("__openui_loading", List.copyOf(loading));
        snapshot.put("__openui_refetching", List.copyOf(refetching));
        snapshot.put("__openui_errors", List.copyOf(errors.values()));
        return Collections.unmodifiableMap(snapshot);
    }

    private boolean pending(String id) {
        var visited = new HashSet<String>();
        var queue = new ArrayDeque<String>();
        queue.add(id);
        while (!queue.isEmpty()) {
            String current = queue.removeFirst();
            var q = queries.get(current);
            if (q == null || !visited.add(current)) continue;
            if (q.pending) return true;
            if (q.key == null) queue.addAll(q.parents);
        }
        return false;
    }

    void sync() {
        var program = session.result();
        var active = new HashSet<String>();
        for (var statement : program.getQueryStatements()) {
            String id = statement.getStatementId();
            active.add(id);
            var q = queries.computeIfAbsent(id, ignored -> new Request());
            var node = program.toQueryNode(statement, session.context());
            q.defaults = node.getDefaults();
            q.parents = Objects.requireNonNullElse(node.getWaitFor(), List.of());
            double interval = Objects.requireNonNullElse(node.getRefreshInterval(), 0d);
            if (interval != q.interval) {
                q.stop();
                q.interval = interval;
            }
            String key = waiting(node) ? null : cacheKey(node);
            if (key == null) {
                q.stop();
                q.version++;
                // A reader that has its result keeps its arguments while a query it reads failed:
                // when the retry succeeds, unchanged arguments do not run again (lang-core 1.3.0).
                if (q.pending || !readsFailed(node)) q.key = null;
                q.pending = false;
                continue;
            }
            if (!key.equals(q.key)) fetch(node, key, q);
            else if (!q.pending) schedule(id, q);
        }
        queries.keySet().removeIf(id -> {
            if (active.contains(id)) return false;
            queries.get(id).stop();
            data.remove(id);
            errors.remove(id);
            return true;
        });
        syncMutations();
        active.addAll(mutations.keySet());
        errors.keySet().retainAll(active);
    }

    /**
     * Matches mutation results to the current definitions. It runs before the root is evaluated,
     * so a frame that reads {@code m.status} sees the same result as {@link #status()}.
     */
    void syncMutations() {
        var mutationIds = new HashSet<String>();
        for (var m : session.result().getMutationStatements()) {
            String id = m.getStatementId();
            mutationIds.add(id);
            String target = session.target(id);
            String previous = definitions.put(id, target);
            // A redefined mutation has not run yet. Whatever its old definition returned, or
            // still returns, belongs to an operation the program no longer describes.
            if (previous != null && !previous.equals(target)) {
                mutations.put(id, idle());
                errors.remove(id);
            } else mutations.putIfAbsent(id, idle());
        }
        mutations.keySet().retainAll(mutationIds);
        definitions.keySet().retainAll(mutationIds);
    }

    // Kotlin can throw a checked OpenUIException from a property getter without
    // declaring it in the JVM signature. Oversized arguments must never reach a tool:
    // the query reports the size-limit error and does not run (§8.1).
    private String cacheKey(QueryNode node) {
        try {
            return node.getCacheKey();
        } catch (Exception failure) {
            if (!(failure instanceof OpenUIException invalid)) throw failure;
            // §8.3: a query error names its statement and tool.
            var error = invalid.getError();
            errors.put(node.getStatementId(), new OpenUIError(OpenUIErrorSource.Query, error.getCode(), error.getMessage(),
                    node.getStatementId(), error.getComponent(), error.getPath(), node.getToolName(), error.getHint(),
                    error.getSeverity()));
            return null;
        }
    }

    private boolean waiting(QueryNode node) {
        if (node.getWaitFor() == null) return false;
        for (String parent : node.getWaitFor()) {
            var upstream = queries.get(parent);
            if (!data.containsKey(parent) || upstream == null || upstream.failed) return true;
        }
        return false;
    }

    private boolean readsFailed(QueryNode node) {
        if (node.getWaitFor() == null) return false;
        for (String parent : node.getWaitFor()) {
            var upstream = queries.get(parent);
            if (upstream != null && upstream.failed) return true;
        }
        return false;
    }

    private void schedule(String id, Request q) {
        if (!polling || provider == null || q.timer != null || !(q.interval > 0) || !Double.isFinite(q.interval)) return;
        q.timer = new PauseTransition(Duration.seconds(q.interval));
        q.timer.setOnFinished(event -> {
            q.timer = null;
            invalidate(id);
            session.changed();
        });
        q.timer.play();
    }

    void invalidate(String id) {
        var q = queries.get(id);
        if (q == null) return;
        if (q.pending) q.retry = true;
        else q.key = null;
    }

    private void fetch(QueryNode node, String key, Request q) {
        String id = node.getStatementId();
        q.stop();
        q.key = key;
        q.pending = true;
        q.retry = false;
        // A failed query keeps its readers waiting until a fetch succeeds, a retry included (§6.1).
        errors.remove(id);
        long version = ++q.version;
        call(id, node.getToolName(), node.getArgs(), OpenUIErrorSource.Query, (value, failure, detail) -> {
            if (queries.get(id) != q || q.version != version) return;
            q.pending = false;
            // State can change between this completion and the next render pulse.
            var statement = session.result().getQueryStatements().stream()
                    .filter(s -> s.getStatementId().equals(id)).findFirst().orElse(null);
            if (statement == null) return;
            var latest = session.result().toQueryNode(statement, session.context());
            if (!waiting(latest) && q.key != null && q.key.equals(cacheKey(latest))) {
                if (failure == null) {
                    data.put(id, value);
                    q.failed = false;
                } else {
                    q.failed = true;
                    errors.put(id, failure);
                }
            } else q.key = null;
            if (q.retry) q.key = null;
            session.changed();
        });
    }

    private static MutationResult idle() { return new MutationResult(MutationResult.Status.Idle, NIL, NIL); }

    /**
     * Run a mutation whose current target is {@code target}. onSuccess continues the action
     * sequence. onStale receives why a completion was discarded: a patch removed or redefined
     * the statement in the meantime. A reset drops both.
     */
    void mutate(String id, String target, Runnable onSuccess, Consumer<String> onStale) {
        var previous = mutations.get(id);
        if (previous != null && previous.getStatus() == MutationResult.Status.Loading) return;
        var program = session.result();
        for (var m : program.getMutationStatements()) {
            if (!id.equals(m.getStatementId())) continue;
            var node = program.toMutationNode(m, session.actionContext());
            var loading = new MutationResult(MutationResult.Status.Loading, NIL, NIL);
            mutations.put(id, loading);
            definitions.put(id, target);
            errors.remove(id);
            session.changed();
            call(id, node.getToolName(), node.getArgs(), OpenUIErrorSource.Mutation, (value, failure, detail) -> {
                String now = session.target(id);
                if (mutations.get(id) != loading || !target.equals(now)) {
                    if (mutations.get(id) == loading) mutations.put(id, idle());
                    onStale.accept(now == null ? "removed" : "redefined");
                    return;
                }
                if (failure == null) {
                    mutations.put(id, new MutationResult(MutationResult.Status.Success, value, NIL));
                    onSuccess.run();
                } else {
                    errors.put(id, failure);
                    mutations.put(id, new MutationResult(MutationResult.Status.Error, NIL, of(detail)));
                }
                session.changed();
            });
            return;
        }
    }

    /** A finished tool call: its value, or its error and the message the tool's failure carried. */
    private interface Completion {
        void accept(OpenUIValue value, OpenUIError error, String detail);
    }

    private void call(String id, String tool, OpenUIValue args, OpenUIErrorSource source,
                      Completion accept) {
        long epoch = generation;
        CompletableFuture<?> future;
        try {
            future = provider == null ? null : provider.call(tool, args instanceof OpenUIObject o ? map(o) : Map.of());
        } catch (RuntimeException ex) {
            future = CompletableFuture.failedFuture(ex);
        }
        boolean missing = future == null;
        List<String> available = missing ? available() : List.of();
        if (missing) future = CompletableFuture.failedFuture(new IllegalArgumentException("[openui] No handler for tool \""
                + tool + "\". Available: " + (available.isEmpty() ? "(none)" : String.join(", ", available))));
        future.whenComplete((result, exception) -> Platform.runLater(() -> {
            if (epoch != generation) return;
            Throwable cause = exception instanceof CompletionException ? exception.getCause() : exception;
            OpenUIValue value = NIL;
            if (cause == null) {
                try { value = of(result); }
                catch (IllegalArgumentException invalid) { cause = invalid; }
            }
            // lang-core's queryManager: the mutation result keeps the thrown message, the error names the tool.
            String message = Objects.toString(cause == null ? null : cause.getMessage(), Objects.toString(cause));
            var error = cause == null ? null : missing
                    ? new OpenUIError(source, OpenUIErrorCode.ToolNotFound, source.name() + " tool \"" + tool + "\" not found",
                            id, source.name(), null, tool,
                            available.isEmpty() ? null : "Available tools: " + String.join(", ", available), null)
                    : new OpenUIError(source, OpenUIErrorCode.ToolError, message, id, source.name(), null, tool, null, null);
            accept.accept(value, error, message);
        }));
    }

    /** The provider's tool names for the tool-not-found hint (§6.4). A failing provider lists none. */
    private List<String> available() {
        if (provider == null) return List.of();
        try {
            var names = provider.toolNames();
            return names == null ? List.of() : names.stream().filter(Objects::nonNull).toList();
        } catch (RuntimeException ex) {
            return List.of();
        }
    }
}
