package dev.openuifx.adapter;

import com.openui.lang.*;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.UUID;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Single-owner incremental parser. Only the live tail uses pending-statement semantics. */
public final class Program {
    private final Library library;
    private final StringBuilder text = new StringBuilder();
    private final List<String> pendingPatches = new ArrayList<>();
    private StreamParser parser;
    private boolean streaming;
    private ParseResult result;

    public Program(Library library) {
        this.library = library;
    }

    public static Library library(String spec) { return Catalog.forRenderer(Library.Companion.fromJson(spec, Map.of())); }
    public String text() { return text.toString(); }
    boolean streaming() { return streaming; }
    ParseResult result() { return result; }

    void push(String delta) {
        if (!streaming) {
            parser = library.stream();
            text.setLength(0);
            streaming = true;
        }
        text.append(delta);
        result = parser.push(delta, false);
    }

    void finish() {
        // §4 rule 7. Kotlin 1.3 StreamParser.finish still rejects an implicitly closed
        // redefinition. The batch parser correctly promotes it on the end signal.
        if (!streaming) return;
        String source = text();
        for (String patch : pendingPatches) source = MergeKt.mergeStatements(source, patch, "root");
        set(source);
    }

    void set(String source) {
        pendingPatches.clear();
        parser = null;
        streaming = false;
        text.setLength(0);
        text.append(source);
        result = library.parse(source);
    }

    void patch(String patch) {
        if (streaming) pendingPatches.add(patch);
        else set(MergeKt.mergeStatements(text(), patch, "root"));
    }

    // Values.Converter hands the exact evaluated String to components. Equal text
    // in a different property must never inherit the unfinished literal's status.
    private final Set<String> truncated = Collections.newSetFromMap(new IdentityHashMap<>());

    boolean truncated(String value) { return truncated.contains(value); }

    void trackTruncation(OpenUIElement root, EvaluationContext context) {
        truncated.clear();
        if (streaming || root == null || !result.getMeta().getIncomplete()) return;

        // Probe only the source tail. Inside a literal the suffix becomes part of
        // that expression (even an empty concatenand), otherwise it is an identifier.
        String marker = "tail" + UUID.randomUUID().toString().replace("-", "");
        String source = text().stripTrailing() + marker;
        TokenList tokens = Lexer.INSTANCE.tokenize(source);
        int last = tokens.getSize() - 1;
        while (last >= 0 && (tokens.kind(last) == TokenKind.EOF || tokens.kind(last) == TokenKind.Newline)) last--;
        if (last < 0 || tokens.kind(last) != TokenKind.Str || !tokens.valueString(last).endsWith(marker)) return;

        var probe = library.parse(source);
        var state = new Store();
        state.initialize(context.getState(), Values.EMPTY);
        for (String key : probe.getStateDeclarations().getKeys()) {
            if (java.util.Objects.equals(context.getState().get(key), result.getStateDeclarations().get(key))) {
                state.set(key, probe.getStateDeclarations().get(key), false);
            }
        }
        var marked = probe.evaluateRoot(new EvaluationContext(state.getSnapshot(), context.getQueryResults(),
                context.getMutationResults(), ignored -> kotlin.Unit.INSTANCE, context.getRegisteredQueries()));
        collect(root, marked, marker, Collections.newSetFromMap(new IdentityHashMap<>()));
    }

    private void collect(OpenUIValue original, OpenUIValue marked, String marker, Set<OpenUIValue> seen) {
        if (original == null || marked == null || !seen.add(marked)) return;
        if (original instanceof OpenUIValue.Str a && marked instanceof OpenUIValue.Str b) {
            if (b.getValue().contains(marker)) truncated.add(a.getValue());
        } else if (original instanceof OpenUIElement a && marked instanceof OpenUIElement b) {
            collect(a.getProps(), b.getProps(), marker, seen);
        } else if (original instanceof OpenUIObject a && marked instanceof OpenUIObject b) {
            for (String name : a.getKeys()) collect(a.get(name), b.get(name), marker, seen);
        } else if (original instanceof OpenUIArray a && marked instanceof OpenUIArray b) {
            for (int i = 0; i < Math.min(a.getItems().size(), b.getItems().size()); i++) {
                collect(a.getItems().get(i), b.getItems().get(i), marker, seen);
            }
        }
    }
}
