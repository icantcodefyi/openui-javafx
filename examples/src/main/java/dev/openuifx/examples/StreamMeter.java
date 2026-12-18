package dev.openuifx.examples;

import com.openui.lang.StreamParser;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.*;
import dev.openuifx.components.StandardComponents;
import javafx.scene.Node;

import java.util.*;
import java.util.function.BiConsumer;

/** Per-message measurements and live statement-to-node tracking across the registry boundary. */
final class StreamMeter {
    private final Set<String> mounted = new HashSet<>();
    private final Map<String, Node> nodesByStatement = new LinkedHashMap<>();
    private final Set<String> newlyMountedStatements = new HashSet<>();
    private final StreamParser parser = StandardLibrary.load().stream();
    private final ArrayDeque<Sample> history = new ArrayDeque<>();
    private record Sample(long nanos, int tokens) {}

    int reused, created, recreated, passes, resolved, pending, rate;
    long firstPaint = -1;
    private long start, paused, lastSample;
    private int total, tokens;
    private boolean done;
    private String lastTouchedId;
    private final BiConsumer<String, Node> onStatementMount;

    StreamMeter(Runnable onPanel) {
        this((id, node) -> { if (onPanel != null) onPanel.run(); });
    }

    StreamMeter(BiConsumer<String, Node> onStatementMount) {
        this.onStatementMount = onStatementMount;
    }

    OpenUIView view() {
        var registry = StandardComponents.createRegistry();
        registry.all().forEach((type, component) -> registry.register(type, new FxComponent() {
            @Override public Node create(UINode node, RenderContext ctx) {
                Node result = component.create(node, ctx);
                if (!mounted.add(node.key())) recreated++;
                created++;
                if (root(node)) passes++;
                trackNode(node.key(), result, true);
                return result;
            }

            @Override public boolean update(Node existing, UINode node, RenderContext ctx) {
                if (!component.update(existing, node, ctx)) return false;
                skipped(existing, node);
                return true;
            }

            @Override public void skipped(Node existing, UINode node) {
                reused++;
                if (root(node)) passes++;
                trackNode(node.key(), existing, false);
            }
        }));
        return new OpenUIView(StandardLibrary.load(), registry);
    }

    private void trackNode(String key, Node fxNode, boolean createdNow) {
        if (fxNode == null) return;
        String exactId = exactStatementId(key);
        if (exactId != null && !exactId.equals("root")) {
            nodesByStatement.put(exactId, fxNode);
            lastTouchedId = exactId;
            if (createdNow && newlyMountedStatements.add(exactId) && onStatementMount != null) {
                onStatementMount.accept(exactId, fxNode);
            }
            return;
        }
        String ownerId = nearestStatementId(key);
        if (ownerId != null && !ownerId.equals("root")) {
            nodesByStatement.putIfAbsent(ownerId, fxNode);
            if (createdNow) lastTouchedId = ownerId;
        }
    }

    /** Returns the statement id when key directly identifies that statement's root component (ends with #id). */
    private static String exactStatementId(String key) {
        int hash = key.lastIndexOf('#');
        if (hash < 0 || hash + 1 >= key.length()) return null;
        String tail = key.substring(hash + 1);
        return (tail.contains(".") || tail.contains("[")) ? null : tail;
    }

    /** Returns the nearest enclosing statement id along the key path. */
    private static String nearestStatementId(String key) {
        int hash = key.lastIndexOf('#');
        if (hash < 0 || hash + 1 >= key.length()) return null;
        String tail = key.substring(hash + 1);
        int cut = tail.length();
        int dot = tail.indexOf('.');
        int bracket = tail.indexOf('[');
        if (dot >= 0) cut = Math.min(cut, dot);
        if (bracket >= 0) cut = Math.min(cut, bracket);
        return cut > 0 ? tail.substring(0, cut) : null;
    }

    /** Resolves the live JavaFX Node to highlight for the active streaming statement. */
    Node nodeForStatement(String statementId) {
        if (statementId != null && !statementId.isEmpty()) {
            Node direct = nodesByStatement.get(statementId);
            if (isLive(direct)) return direct;
        }
        if (lastTouchedId != null) {
            Node recent = nodesByStatement.get(lastTouchedId);
            if (isLive(recent)) return recent;
        }
        Node fallback = null;
        for (Node candidate : nodesByStatement.values()) {
            if (isLive(candidate)) fallback = candidate;
        }
        return fallback;
    }

    String lastTouchedStatement() {
        return lastTouchedId;
    }

    private static boolean isLive(Node node) {
        return node != null && node.getScene() != null && node.isVisible()
                && node.getLayoutBounds().getWidth() > 0 && node.getLayoutBounds().getHeight() > 0;
    }

    // Values.node uses root[#id] for the root and dotted property paths below it.
    private static boolean root(UINode node) {
        return node.key().equals("root") || (node.key().startsWith("root#") && !node.key().contains("."));
    }

    void start(String replay) {
        total = replay.isEmpty() ? 0 : StandardLibrary.load().parse(replay).getMeta().getStatementCount();
        pending = total;
        start = System.nanoTime();
    }

    void pause() {
        if (paused == 0) paused = System.nanoTime();
    }

    void resume() {
        if (paused != 0) start += System.nanoTime() - paused;
        paused = 0;
    }

    void layout(OpenUIView view) {
        if (firstPaint < 0 && view.getHeight() > 0 && !view.getChildren().isEmpty()
                && view.getChildren().get(0).getLayoutBounds().getHeight() > 0) {
            firstPaint = (System.nanoTime() - start) / 1_000_000;
        }
    }

    // Mirror the same stream with the public parser for statement metadata.
    void read(String delta, String source, boolean finished) {
        var meta = finished ? StandardLibrary.load().parse(source).getMeta() : parser.push(delta, false).getMeta();
        resolved = Math.max(0, meta.getStatementCount() - (meta.getIncomplete() ? 1 : 0));
        pending = Math.max(total - resolved, meta.getUnresolved().size() + (meta.getIncomplete() ? 1 : 0));
        tokens = tokens(source);
        done = finished;
    }

    // Roughly the parser's tokens: strings, numbers, $, @ and plain names, two-character operators
    // and single punctuation. The meter shows a rate, so it needs no exact lexer.
    private static final java.util.regex.Pattern TOKEN = java.util.regex.Pattern.compile(
            "\"(?:\\\\.|[^\"\\\\])*\"?|'(?:\\\\.|[^'\\\\])*'?|-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d*)?"
                    + "|[$@]?[A-Za-z_]\\w*|==|!=|>=|<=|&&|\\|\\||[^\\s\\w]");

    static int tokens(String source) {
        int count = 0;
        var matcher = TOKEN.matcher(source);
        while (matcher.find()) count++;
        return count;
    }

    /** Sample a one-second window at 8 Hz. Freeze the whole-run average on completion. */
    Integer sample() {
        if (start == 0 || paused != 0) return null;
        long elapsed = System.nanoTime() - start;
        if (lastSample < 0 || (!done && elapsed - lastSample < 125_000_000)) return null;
        while (!history.isEmpty() && elapsed - history.peekFirst().nanos > 1_125_000_000) history.removeFirst();
        Sample base = history.isEmpty() || done ? new Sample(0, 0) : history.peekFirst();
        rate = (int) Math.round((tokens - base.tokens) * 1e9 / Math.max(1, elapsed - base.nanos));
        history.addLast(new Sample(elapsed, tokens));
        lastSample = done ? -1 : elapsed;
        return rate;
    }
}
