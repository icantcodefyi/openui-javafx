package dev.openuifx.examples;

import com.openui.lang.Lexer;
import com.openui.lang.StreamParser;
import com.openui.lang.TokenKind;
import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.*;
import dev.openuifx.components.StandardComponents;
import javafx.scene.Node;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

/** Per-message measurements. The renderer has no public counters, so observe its registry boundary. */
final class StreamMeter {
    private final Set<String> mounted = new HashSet<>();
    private final StreamParser parser = StandardLibrary.load().stream();
    private final ArrayDeque<Sample> history = new ArrayDeque<>();
    private record Sample(long nanos, int tokens) {}

    int reused, created, recreated, passes, resolved, pending, rate;
    long firstPaint = -1;
    private long start, paused, lastSample;
    private int total, tokens;
    private boolean done;
    private final Runnable onPanel;

    StreamMeter(Runnable onPanel) {
        this.onPanel = onPanel;
    }

    OpenUIView view() {
        var registry = StandardComponents.createRegistry();
        registry.all().forEach((type, component) -> registry.register(type, new FxComponent() {
            @Override public Node create(UINode node, RenderContext ctx) {
                Node result = component.create(node, ctx);
                if (!mounted.add(node.key())) recreated++;
                created++;
                if (root(node)) passes++;
                if (type.equals("Card")) onPanel.run();
                return result;
            }

            @Override public boolean update(Node existing, UINode node, RenderContext ctx) {
                if (!component.update(existing, node, ctx)) return false;
                reused++;
                if (root(node)) passes++;
                return true;
            }
        }));
        return new OpenUIView(StandardLibrary.load(), registry);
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
        var lex = Lexer.INSTANCE.tokenize(source);
        tokens = 0;
        for (int i = 0; i < lex.getSize(); i++) {
            if (lex.kind(i) != TokenKind.Newline && lex.kind(i) != TokenKind.EOF) tokens++;
        }
        done = finished;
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
