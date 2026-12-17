package dev.openuifx.adapter;

import com.openui.lang.*;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.UUID;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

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
        for (String patch : pendingPatches) source = merge(source, patch);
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
        else set(merge(text(), patch));
    }

    private String merge(String source, String patch) {
        // §7 and editing/006 keep orphans on ordinary edits without "root".
        // Extend pruning only when replacing the §2.2 fallback entry itself.
        var current = streaming ? library.parse(source) : result;
        String entryId = "root";
        if (current != null && current.getHasRoot() && current.getMeta().getErrors().stream()
                .anyMatch(error -> error.getCode() == OpenUIErrorCode.NoRoot)) {
            var entry = current.evaluateRoot(new EvaluationContext());
            if (entry != null && entry.getStatementId() != null) {
                // An empty base normalizes fences and skips incomplete patch statements.
                var edits = Definitions.of(MergeKt.mergeStatements("", patch, "root"));
                if (!edits.defines("root") && edits.defines(entry.getStatementId()))
                    entryId = entry.getStatementId();
            }
        }
        return MergeKt.mergeStatements(source, patch, entryId);
    }

    // Values.Converter hands the exact evaluated String to components. Equal text
    // in a different property must never inherit the unfinished literal's status.
    private final Set<String> truncated = Collections.newSetFromMap(new IdentityHashMap<>());

    private final Set<OpenUIActionPlanValue> unsafePlans = Collections.newSetFromMap(new IdentityHashMap<>());

    private final Set<OpenUIElement> missingActions = Collections.newSetFromMap(new IdentityHashMap<>());

    boolean missingAction(OpenUIElement element) { return missingActions.contains(element); }
    boolean truncated(OpenUIActionPlanValue plan) { return unsafePlans.contains(plan); }
    boolean truncated(String value) { return truncated.contains(value); }

    private static final Pattern ACTION_TAIL = Pattern.compile("@[A-Za-z0-9_]*+(?:\\s*+\\(\\s*+)?([)\\]\\s]*)$");

    void trackTruncation(OpenUIElement root, EvaluationContext context) {
        truncated.clear();
        unsafePlans.clear();
        missingActions.clear();
        if (streaming || root == null) return;
        boolean unknownCall = result.getMeta().getErrors().stream()
                .anyMatch(error -> error.getCode() == OpenUIErrorCode.UnknownFunction);
        if (!result.getMeta().getIncomplete() && !unknownCall) return;

        // Probe only the source tail. Inside a literal the suffix becomes part of
        // that expression (even an empty concatenand), otherwise it is an identifier.
        String marker = "tail" + UUID.randomUUID().toString().replace("-", "");
        String tail = text().stripTrailing();
        // A pending escape (including a partial Unicode escape) must not eat the marker.
        String source = tail + "0000" + marker;
        TokenList tokens = Lexer.INSTANCE.tokenize(source);
        int last = tokens.getSize() - 1;
        while (last >= 0 && (tokens.kind(last) == TokenKind.EOF || tokens.kind(last) == TokenKind.Newline)) last--;
        if (last < 0) return;
        if (tokens.kind(last) != TokenKind.Str || !tokens.valueString(last).endsWith(marker)) {
            // A dangling @name evaluates to null or disappears from Action([...]).
            // Substitute a real step to locate just the affected slot or sequence.
            var call = ACTION_TAIL.matcher(tail);
            if (!call.find()) return;
            String closing = call.group(1);
            if (!closing.isBlank()) {
                if (!unknownCall) return;
                closing = closing.stripLeading().substring(1);
            }
            source = tail.substring(0, call.start()) + "@ToAssistant(\"" + marker + "\")" + closing;
        }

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
        } else if (original instanceof OpenUIActionPlanValue a && marked instanceof OpenUIActionPlanValue b) {
            // Check the entire plan before any step can have side effects. @Set
            // keeps an unevaluated expression whose identity changes on every parse.
            if (a.getSteps().size() != b.getSteps().size()) unsafePlans.add(a);
            for (int i = 0; i < b.getSteps().size() && !unsafePlans.contains(a); i++) {
                var step = b.getSteps().get(i);
                if (step instanceof ActionStep.SetState set) {
                    Ast.INSTANCE.walk(set.getValueAst(), node -> {
                        if (node instanceof AstNode.Str str && str.getValue().contains(marker)) unsafePlans.add(a);
                        return kotlin.Unit.INSTANCE;
                    });
                } else if (!step.equals(a.getSteps().get(i))) unsafePlans.add(a);
            }
        } else if (original instanceof OpenUIElement a && marked instanceof OpenUIElement b) {
            if (!(a.getProps().get("action") instanceof OpenUIActionPlanValue)
                    && b.getProps().get("action") instanceof OpenUIActionPlanValue) missingActions.add(a);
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
