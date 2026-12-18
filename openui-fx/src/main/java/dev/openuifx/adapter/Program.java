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
    private ResponseContent response;
    // Where text starts in the streamed response, or -1 when text is a decoded section.
    private int slice;
    private boolean retried;
    private boolean streaming;
    private ParseResult result;
    private final String marker = "tail" + UUID.randomUUID().toString().replace("-", "");
    private ParseResult actionProbe;
    private ParseResult tailActionProbe;
    // Whether the response held any text, and why the parser could not read it, if it threw.
    private boolean responded;
    private RuntimeException failure;
    // Runs before each parse step. Tests replace it to make the parser throw.
    Runnable beforeParse = () -> {};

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
            var snapshot = pending;
            String appended = inline == null ? null : text.substring(renderedLength);
            pending = null;
            renderedLength = text.length();
            guard(() -> {
                result = inline == null ? null : inline.append(appended);
                if (result == null) {
                    String source = text();
                    result = LanguageRules.apply(library, source, snapshot, true);
                    inline = InlineTail.start(library, source, result);
                }
            });
        }
        return result;
    }

    /** Whether the response, before its program was extracted, held any text. */
    boolean responded() { return responded; }

    /** Why the parser could not read the current text, or null when it did. */
    RuntimeException failure() { return failure; }

    /**
     * Runs a parse step. A parser that throws leaves no result, as in lang-core's renderer,
     * and a stream stops parsing until its end signal, when the whole text is parsed again.
     */
    private void guard(Runnable step) {
        if (failure != null) return;
        try {
            beforeParse.run();
            step.run();
        } catch (RuntimeException e) {
            fail(e);
        } catch (StackOverflowError e) {
            fail(new IllegalStateException("Maximum nesting exceeded", e));
        }
    }

    private void fail(RuntimeException e) {
        failure = e;
        result = null;
        pending = null;
        inline = null;
        actionProbe = null;
        tailActionProbe = null;
    }

    void push(String delta) {
        if (!streaming) {
            response = new ResponseContent();
            slice = 0;
            parser = library.stream();
            actionProbe = null;
            tailActionProbe = null;
            text.setLength(0);
            streaming = true;
            responded = false;
            failure = null;
            result = null;
        }
        responded |= !delta.isEmpty();
        // A retry section or a trailer can replace or shorten the visible
        // program. Only restart the parser when it is no longer an append.
        int attempt = response.attempt();
        boolean open = response.push(delta);
        if (response.attempt() != attempt && !text.toString().isBlank()) retried = true;
        if (open) {
            CharSequence raw = response.raw();
            int from = response.start(), to = response.end();
            if ((slice != from || to - from < text.length()) && !continues(raw, from, to)) restart();
            slice = from;
            delta = raw.subSequence(from + text.length(), to).toString();
        } else {
            String content = response.content();
            if (!content.startsWith(text.toString())) restart();
            slice = -1;
            delta = content.substring(text.length());
        }
        text.append(delta);
        // StreamParser.push records the scan immediately but materializes its snapshot lazily.
        // Advance it even on a cache hit so a structural edit can fall back without replay.
        String appended = delta;
        guard(() -> pending = parser.push(appended, false));
    }

    /** Whether raw[from, to) starts with the current text. */
    private boolean continues(CharSequence raw, int from, int to) {
        if (to - from < text.length()) return false;
        for (int i = 0; i < text.length(); i++) if (raw.charAt(from + i) != text.charAt(i)) return false;
        return true;
    }

    private void restart() {
        inline = null;
        failure = null;
        parser = library.stream();
        text.setLength(0);
    }

    /** Whether a retry section replaced the program shown, once per retry. */
    boolean takeRetry() {
        boolean value = retried;
        retried = false;
        return value;
    }

    void finish() {
        // §4 rule 7. Kotlin 1.3 StreamParser.finish still rejects an implicitly closed
        // redefinition. The batch parser correctly promotes it on the end signal.
        if (!streaming) return;
        String source = response.finish();
        String merged;
        try {
            merged = source;
            for (String patch : pendingPatches) merged = merge(merged, patch);
        } catch (RuntimeException e) {
            load(source);
            fail(e);
            return;
        }
        load(merged);
    }

    /** Replace the program with the one a complete response holds. */
    void set(String message) {
        responded = !message.isEmpty();
        load(ResponseContent.program(message));
    }

    private void load(String source) {
        response = null;
        pendingPatches.clear();
        parser = null;
        pending = null;
        inline = null;
        streaming = false;
        text.setLength(0);
        text.append(source);
        failure = null;
        result = null;
        actionProbe = null;
        tailActionProbe = null;
        guard(() -> {
            result = parse(source);
            String marked = ActionSource.probe(source, result.getMeta(), marker);
            actionProbe = marked == null ? null : parse(marked);
            tailActionProbe = result.getMeta().getIncomplete() ? parse(withTailAction(source)) : null;
        });
    }

    // A response can end inside a call before its action argument: Button("Delete", was cut
    // before @Run(delete). Give the innermost open call an action at the cut, so a button that
    // would have received one counts as missing its action instead of sending its label.
    // A name cut at the end, as in Button("Delete", Act, may be that action: it takes its place.
    private String withTailAction(String source) {
        var tokens = Lexer.INSTANCE.tokenize(source);
        int last = tokens.getSize() - 1;
        while (last >= 0 && (tokens.kind(last) == TokenKind.EOF || tokens.kind(last) == TokenKind.Newline)) last--;
        String action = "@ToAssistant(\"" + marker + "\")";
        if (last >= 0 && (tokens.kind(last) == TokenKind.Ident || tokens.kind(last) == TokenKind.Type)
                && source.endsWith(tokens.text(last)))
            return source.substring(0, source.length() - tokens.text(last).length()) + action;
        boolean separated = last < 0 || tokens.kind(last) == TokenKind.Comma || tokens.kind(last) == TokenKind.LParen;
        return source + (separated ? "" : ", ") + action;
    }

    private ParseResult parse(String source) {
        return LanguageRules.apply(library, source, library.parse(source), false);
    }

    void patch(String patch) {
        if (streaming) {
            pendingPatches.add(patch);
            return;
        }
        String merged;
        try {
            merged = merge(text(), patch);
        } catch (RuntimeException e) {
            fail(e);
            return;
        }
        load(merged);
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

    // OpenUIElement.partial applies to the whole evaluation. Mark just the open
    // Input so references and identical sibling fields resolve independently.
    private void probeInput(OpenUIElement root, EvaluationContext context, Safety safety) {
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
                probe(root, context, parse(marked), safety);
            }
            return;
        }
    }

    /** What is unfinished in {@code root}, the evaluation of the current result. */
    Safety trackTruncation(OpenUIElement root, EvaluationContext context) {
        if (root == null) return Safety.NONE;
        var safety = new Safety();
        if (streaming) {
            if (result.getMeta().getIncomplete()) probeInput(root, context, safety);
            return safety;
        }
        if (actionProbe != null) probe(root, context, actionProbe, safety);
        if (!result.getMeta().getIncomplete()) return safety;
        if (tailActionProbe != null) probe(root, context, tailActionProbe, safety);

        // An unfinished literal can also reach an action through a reference.
        var strings = stringProbe();
        if (strings != null) probe(root, context, strings, safety);
        return safety;
    }

    // The finished text with a marker at the end of the string it leaves open, or null.
    private ParseResult stringProbe() {
        if (streaming || result == null || !result.getMeta().getIncomplete()) return null;
        String tail = text().stripTrailing();
        // A pending escape (including a partial Unicode escape) must not eat the marker.
        String source = tail + "0000" + marker;
        TokenList tokens = Lexer.INSTANCE.tokenize(source);
        int last = tokens.getSize() - 1;
        while (last >= 0 && (tokens.kind(last) == TokenKind.EOF || tokens.kind(last) == TokenKind.Newline)) last--;
        return last >= 0 && tokens.kind(last) == TokenKind.Str && tokens.valueString(last).endsWith(marker) ? parse(source) : null;
    }

    /**
     * Whether mutation {@code id} would send the string the end of the text left open, directly
     * or through a reference or a state default the user has not changed.
     */
    boolean truncatedArgs(String id, EvaluationContext context) {
        var probe = stringProbe();
        if (probe == null) return false;
        for (var statement : probe.getMutationStatements()) {
            if (statement.getStatementId().equals(id))
                return marked(probe.toMutationNode(statement, probeContext(context, probe)).getArgs());
        }
        return false;
    }

    private boolean marked(OpenUIValue value) {
        if (value instanceof OpenUIValue.Str str) return str.getValue().contains(marker);
        if (value instanceof OpenUIObject object) {
            for (String key : object.getKeys()) if (marked(object.get(key))) return true;
        } else if (value instanceof OpenUIArray array) {
            for (OpenUIValue item : array.getItems()) if (marked(item)) return true;
        }
        return false;
    }

    private void probe(OpenUIElement root, EvaluationContext context, ParseResult probe, Safety safety) {
        var marked = probe.evaluateRoot(probeContext(context, probe));
        collect(root, marked, Collections.newSetFromMap(new IdentityHashMap<>()), safety);
    }

    private EvaluationContext probeContext(EvaluationContext context, ParseResult probe) {
        var state = new Store();
        state.initialize(context.getState(), Values.EMPTY);
        for (String key : probe.getStateDeclarations().getKeys()) {
            if (java.util.Objects.equals(context.getState().get(key), result.getStateDeclarations().get(key))) {
                state.set(key, probe.getStateDeclarations().get(key), false);
            }
        }
        return new EvaluationContext(state.getSnapshot(), context.getQueryResults(),
                context.getMutationResults(), ignored -> kotlin.Unit.INSTANCE, context.getRegisteredQueries());
    }

    private void collect(OpenUIValue original, OpenUIValue marked, Set<OpenUIValue> seen, Safety safety) {
        if (original == null || marked == null || !seen.add(marked)) return;
        if (original instanceof OpenUIValue.Str a && marked instanceof OpenUIValue.Str b) {
            if (b.getValue().contains(marker)) safety.markTruncated(a.getValue());
        } else if (original instanceof OpenUIActionPlanValue a && marked instanceof OpenUIActionPlanValue b) {
            // Check the entire plan before any step can have side effects. @Set
            // keeps an unevaluated expression whose identity changes on every parse.
            if (a.getSteps().size() != b.getSteps().size()) safety.markUnsafe(a);
            for (int i = 0; i < b.getSteps().size() && !safety.unsafe(a); i++) {
                var step = b.getSteps().get(i);
                if (step instanceof ActionStep.SetState set) {
                    Ast.INSTANCE.walk(set.getValueAst(), node -> {
                        if (node instanceof AstNode.Str str && str.getValue().contains(marker)) safety.markUnsafe(a);
                        return kotlin.Unit.INSTANCE;
                    });
                } else if (!step.equals(a.getSteps().get(i))) safety.markUnsafe(a);
            }
        } else if (original instanceof OpenUIElement a && marked instanceof OpenUIElement b) {
            if (streaming && b.getProps().get("name") instanceof OpenUIValue.Str name && marker.equals(name.getValue())) {
                safety.openInput = a;
                return;
            }
            if (!(a.getProps().get("action") instanceof OpenUIActionPlanValue)
                    && b.getProps().get("action") instanceof OpenUIActionPlanValue) safety.markMissing(a);
            collect(a.getProps(), b.getProps(), seen, safety);
        } else if (original instanceof OpenUIObject a && marked instanceof OpenUIObject b) {
            for (String name : a.getKeys()) collect(a.get(name), b.get(name), seen, safety);
        } else if (original instanceof OpenUIArray a && marked instanceof OpenUIArray b) {
            for (int i = 0; i < Math.min(a.getItems().size(), b.getItems().size()); i++) {
                collect(a.getItems().get(i), b.getItems().get(i), seen, safety);
            }
        }
    }
}
