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
    private InlineTail inline;
    private int renderedLength;
    private ParseResult pending;
    private StringBuilder envelope;
    private boolean streaming;
    private ParseResult result;
    private final String marker = "tail" + UUID.randomUUID().toString().replace("-", "");
    private ParseResult actionProbe;

    public Program(Library library) {
        this.library = library;
    }

    public static Library library(String spec) {
        var library = Library.Companion.fromJson(spec, Map.of());
        String root = library.getRootName();
        if (root != null && !library.getComponentNames().contains(root))
            throw new IllegalArgumentException("Root component \"" + root + "\" was not found in components");
        return Catalog.forRenderer(library);
    }
    public String text() { return text.toString(); }
    boolean streaming() { return streaming; }
    ParseResult result() {
        // Several pushes can share a flush. Materialize only the last snapshot.
        if (pending != null) {
            result = inline == null ? null : inline.append(text.substring(renderedLength));
            if (result == null) {
                String source = text();
                result = LanguageRules.apply(library, source, pending, true);
                inline = InlineTail.start(library, source, result);
            }
            pending = null;
            renderedLength = text.length();
        }
        return result;
    }

    void push(String delta) {
        if (!streaming) {
            envelope = new StringBuilder();
            parser = library.stream();
            actionProbe = null;
            text.setLength(0);
            streaming = true;
        }
        if (envelope != null) {
            String raw = envelope.append(delta).toString();
            String content = ResponseContent.program(raw, true);
            if (!ResponseContent.possibleHeader(raw)) envelope = null;
            // A replacement section or a held-back marker can shorten the
            // visible program. Only restart when it is no longer an append.
            if (!content.startsWith(text.toString())) {
                inline = null;
                parser = library.stream();
                text.setLength(0);
            }
            delta = content.substring(text.length());
        }
        text.append(delta);
        // StreamParser.push records the scan immediately but materializes its snapshot lazily.
        // Advance it even on a cache hit so a structural edit can fall back without replay.
        pending = parser.push(delta, false);
    }

    void finish() {
        // §4 rule 7. Kotlin 1.3 StreamParser.finish still rejects an implicitly closed
        // redefinition. The batch parser correctly promotes it on the end signal.
        if (!streaming) return;
        String source = envelope == null ? text() : ResponseContent.program(envelope.toString(), false);
        for (String patch : pendingPatches) source = merge(source, patch);
        set(source);
    }

    void set(String source) {
        envelope = null;
        source = ResponseContent.program(source, false);
        pendingPatches.clear();
        parser = null;
        pending = null;
        inline = null;
        streaming = false;
        text.setLength(0);
        text.append(source);
        result = parse(source);
        String marked = ActionSource.probe(source, result.getMeta(), marker);
        actionProbe = marked == null ? null : parse(marked);
    }

    private ParseResult parse(String source) {
        return LanguageRules.apply(library, source, library.parse(source), false);
    }

    void patch(String patch) {
        if (streaming) pendingPatches.add(patch);
        else set(merge(text(), patch));
    }

    private String merge(String source, String patch) {
        // §7 and editing/006 keep orphans on ordinary edits without "root".
        // Extend pruning only when replacing the §2.2 fallback entry itself.
        var current = streaming ? parse(source) : result;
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

    private OpenUIElement openInput;
    OpenUIElement openInput() { return openInput; }

    // OpenUIElement.partial applies to the whole evaluation. Mark just the open
    // Input so references and identical sibling fields resolve independently.
    private void probeInput(OpenUIElement root, EvaluationContext context) {
        if (text.lastIndexOf("Input") < 0) return;
        String source = text();
        var tokens = Lexer.INSTANCE.tokenize(source);
        int depth = 0;
        for (int i = tokens.getSize() - 1; i > 0; i--) {
            if (tokens.kind(i) == TokenKind.RParen) depth++;
            if (tokens.kind(i) != TokenKind.LParen) continue;
            if (depth > 0) {
                depth--;
                continue;
            }
            int name = i - 1;
            while (name >= 0 && tokens.kind(name) == TokenKind.Newline) name--;
            if (name >= 0 && tokens.kind(name) == TokenKind.Type && tokens.text(name).equals("Input")) {
                String marked = source.substring(0, tokens.start(name)) + "Input(\"" + marker + "\")";
                probe(root, context, parse(marked));
            }
            return;
        }
    }

    void trackTruncation(OpenUIElement root, EvaluationContext context) {
        truncated.clear();
        unsafePlans.clear();
        missingActions.clear();
        openInput = null;
        if (root == null) return;
        if (streaming) {
            if (result.getMeta().getIncomplete()) probeInput(root, context);
            return;
        }
        if (actionProbe != null) probe(root, context, actionProbe);
        if (!result.getMeta().getIncomplete()) return;

        // An unfinished literal can also reach an action through a reference.
        String tail = text().stripTrailing();
        // A pending escape (including a partial Unicode escape) must not eat the marker.
        String source = tail + "0000" + marker;
        TokenList tokens = Lexer.INSTANCE.tokenize(source);
        int last = tokens.getSize() - 1;
        while (last >= 0 && (tokens.kind(last) == TokenKind.EOF || tokens.kind(last) == TokenKind.Newline)) last--;
        if (last < 0) return;
        if (tokens.kind(last) == TokenKind.Str && tokens.valueString(last).endsWith(marker))
            probe(root, context, parse(source));
    }

    private void probe(OpenUIElement root, EvaluationContext context, ParseResult probe) {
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
            if (streaming && b.getProps().get("name") instanceof OpenUIValue.Str name && marker.equals(name.getValue())) {
                openInput = a;
                return;
            }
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
