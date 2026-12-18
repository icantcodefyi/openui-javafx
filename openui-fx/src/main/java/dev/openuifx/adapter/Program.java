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
    // The response's program as written, and as the parser reads it (ParserText):
    // offsets of the scanner, the parser and every probe are offsets into the parser's text.
    private final StringBuilder text = new StringBuilder();
    private final List<String> pendingPatches = new ArrayList<>();
    private StreamParser parser;
    private InlineTail inline;
    private int renderedLength;
    // While streaming, the parser has read source[0, shown): the text without a tail not worth showing,
    // with the slots that compute with a statement still arriving held (HeldValues).
    private final TailScanner scanner;
    private final ParserText parsed;
    private final HeldValues held;
    private HeldValues.Shown holding;
    private boolean reparse;
    private int shown;
    /** What the stream showed when unsettled values were turned on. */
    private int settledShown;
    private boolean started;
    private String textCache, sourceCache, shownCache;
    // The component the shown text leaves open innermost, or "", and its offset. An open Input
    // is probed once per parse: whether more arguments may follow decides how it masks.
    private String openType = "";
    private int openAt = -1;
    private ParseResult inputProbe;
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
    // Counts changes to the text and to what is shown, so a frame's lazy probe never reads a later state.
    private int generation;
    // Whether the response held any text, and why the parser could not read it, if it threw.
    private boolean responded;
    private RuntimeException failure;
    // Runs before each parse step. Tests replace it to make the parser throw.
    Runnable beforeParse = () -> {};

    // Whether the stream shows only the settled prefix (TailScanner). Parser conformance tests and
    // OpenUIView.setShowUnsettledValues turn it off. With it off, the view still waits for an escape
    // to end, but parser conformance tests show it partial too.
    private boolean settled;
    private final boolean escapes;

    public Program(Library library) { this(library, true); }

    /** A program that parses every streamed prefix as it is when {@code settled} is false. */
    Program(Library library, boolean settled) {
        this.library = library;
        this.settled = settled;
        escapes = settled;
        scanner = new TailScanner(library);
        parsed = new ParserText(scanner);
        held = new HeldValues(library);
    }

    public static Library library(String spec) {
        var library = Library.Companion.fromJson(spec, Map.of());
        String root = library.getRootName();
        if (root != null && !library.getComponentNames().contains(root))
            throw new IllegalArgumentException("Root component \"" + root + "\" was not found in components");
        return Catalog.forRenderer(library);
    }
    public String text() {
        if (textCache == null) textCache = text.toString();
        return textCache;
    }

    /** {@link #text()} as the parser reads it. */
    String source() {
        if (sourceCache == null) sourceCache = parsed.source().toString();
        return sourceCache;
    }

    /** The text the current result was parsed from: while streaming, a prefix of {@link #source()}. */
    String shown() {
        if (!streaming) return source();
        if (shownCache == null) shownCache = holding != null ? holding.text()
                : shown == parsed.length() ? source() : parsed.source().subSequence(0, shown).toString();
        return shownCache;
    }

    /**
     * Whether the stream shows only what has settled, the default, or every prefix as the parser
     * closes it, except an escape the prefix leaves partial. Takes effect at once: the text read so
     * far is shown again under the new policy.
     */
    void settled(boolean settled) {
        if (this.settled == settled) return;
        this.settled = settled;
        if (!streaming || !started || failure != null) return;
        // The frame changes now, not with the next chunk. Settled again, it goes back to the last
        // settled frame, or further if more has settled since.
        if (settled) {
            int back = Math.max(end(scanner, parsed.source(), library), Math.min(settledShown, shown));
            if (back < shown) {
                shown = back;
                reparse = true;
            }
        } else settledShown = shown;
        advance(false);
    }

    boolean streaming() { return streaming; }
    ParseResult result() {
        // Several pushes can share a flush. Materialize only the last snapshot.
        if (pending != null) {
            var snapshot = pending;
            String source = shown();
            String appended = inline == null ? null : source.substring(renderedLength);
            pending = null;
            renderedLength = source.length();
            guard(() -> {
                result = inline == null ? null : inline.append(appended);
                if (result == null) {
                    result = LanguageRules.apply(library, source, snapshot, true);
                    inline = holding == null ? InlineTail.start(library, source, result) : null;
                }
                inputProbe = openType.equals("Input") && result.getMeta().getIncomplete()
                        ? parse(source.substring(0, openAt) + "Input(\"" + marker + "\")") : null;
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
        RuntimeException e = attempt(step);
        if (e != null) fail(e);
    }

    /** Runs a parse step, including the parse in a patch merge, and returns what it threw, or null. */
    private RuntimeException attempt(Runnable step) {
        try {
            beforeParse.run();
            step.run();
            return null;
        } catch (RuntimeException e) {
            return e;
        } catch (StackOverflowError e) {
            return new IllegalStateException("Maximum nesting exceeded", e);
        }
    }

    private void fail(RuntimeException e) {
        failure = e;
        result = null;
        pending = null;
        inline = null;
        actionProbe = null;
        tailActionProbe = null;
        inputProbe = null;
    }

    /**
     * How much of {@code text} can be shown: {@link TailScanner#end}, except that a {@code $name}
     * alone in a bindable argument is shown. It may be a binding still being named, which the session
     * reports as provisional so the component can wait for the name instead of binding nothing.
     */
    static int end(TailScanner scanner, CharSequence text, Library library) {
        int argument = scanner.stateArgument();
        if (argument >= 0) {
            String type = word(text, scanner.callee());
            var params = library.componentParams(type);
            if (params != null && argument < params.size() && library.isBindable(type, params.get(argument).getName()))
                return text.length();
        }
        return scanner.end();
    }

    /** How far a held tail may run past the shown text before it is shown anyway. */
    static final int HOLD_LIMIT = 256;

    /**
     * Where the shown text ends after the text grew to {@code length}, given where it ended
     * before and where {@link TailScanner#end} says it can end now. A tail that starts before the
     * shown text keeps the last frame until it settles. One that holds a component call is shown
     * anyway once it grows past {@link #HOLD_LIMIT}, so the components in it stream. One that holds
     * values alone, such as arithmetic, waits to settle, since each prefix may show a wrong value.
     */
    static int nextShown(TailScanner scanner, int shown, int end, int length) {
        if (end >= shown) return end;
        return length - shown > HOLD_LIMIT && scanner.componentFrom(end) ? length : shown;
    }

    void push(String delta) {
        if (!streaming) {
            response = new ResponseContent();
            slice = 0;
            parser = library.stream();
            actionProbe = null;
            tailActionProbe = null;
            text.setLength(0);
            parsed.reset();
            held.reset();
            holding = null;
            reparse = false;
            sourceCache = null;
            shown = 0;
            settledShown = 0;
            started = false;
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
        textCache = null;
        int moved = parsed.append(text, shown);
        sourceCache = null;
        if (moved >= 0) {
            // A string's raw characters were written again: the parser reads the new text from the start.
            parser = library.stream();
            inline = null;
            held.reset();
            shown = moved;
            reparse = true;
        }
        advance(!delta.isEmpty());
    }

    /** Shows what the policy lets the stream show of the text read so far. */
    private void advance(boolean grew) {
        generation++;
        CharSequence source = parsed.source();
        int end = end(scanner, source, library);
        int escape = escapes ? scanner.partialEscape() : -1;
        int next = settled ? nextShown(scanner, shown, end, source.length())
                : escape >= 0 ? Math.max(shown, escape) : source.length();
        // Nothing new to show: keep the frame. A fresh parser and an empty push still parse.
        if (!reparse && (next < shown || next == shown && started && grew)) return;
        if (next < shown) next = shown;
        started = true;
        var holds = settled ? held.apply(source, next, scanner) : null;
        if (holds == null && holding == null && !reparse) {
            // StreamParser.push records the scan immediately but materializes its snapshot lazily.
            // Advance it even on a cache hit so a structural edit can fall back without replay.
            String appended = source.subSequence(shown, next).toString();
            guard(() -> pending = parser.push(appended, false));
        } else {
            // Held slots rewrite text before the end: set appends when only the end grew.
            String whole = holds != null ? holds.text() : source.subSequence(0, next).toString();
            inline = null;
            guard(() -> pending = parser.set(whole, false));
        }
        reparse = false;
        holding = holds;
        shown = next;
        shownCache = null;
        // The shown text leaves open the calls whose brackets it holds.
        openAt = next == source.length() || next == end ? scanner.openCall(next) : -1;
        if (openAt >= next) openAt = -1;
        if (holds != null && openAt >= 0) openAt = openAt >= holds.tail() ? openAt + holds.shift() : -1;
        String parsedText = shown();
        openType = openAt < 0 || !Character.isUpperCase(parsedText.charAt(openAt)) ? "" : word(parsedText, openAt);
    }

    private static String word(CharSequence text, int start) {
        int end = start;
        while (end < text.length() && (Character.isLetterOrDigit(text.charAt(end)) || text.charAt(end) == '_')) end++;
        return text.subSequence(start, end).toString();
    }

    /** The component whose call the shown text leaves open innermost, or "" for none. */
    String openType() { return streaming ? openType : ""; }

    /** Whether raw[from, to) starts with the current text. */
    private boolean continues(CharSequence raw, int from, int to) {
        if (to - from < text.length()) return false;
        for (int i = 0; i < text.length(); i++) if (raw.charAt(from + i) != text.charAt(i)) return false;
        return true;
    }

    private void restart() {
        generation++;
        inline = null;
        failure = null;
        parser = library.stream();
        text.setLength(0);
        textCache = null;
        parsed.reset();
        held.reset();
        holding = null;
        reparse = false;
        sourceCache = null;
        shown = 0;
        started = false;
        shownCache = null;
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
        String[] merged = {source};
        RuntimeException e = pendingPatches.isEmpty() ? null
                : attempt(() -> { for (String patch : pendingPatches) merged[0] = merge(merged[0], patch); });
        if (e == null && !pendingPatches.isEmpty()) patched(merged[0]);
        load(e == null ? merged[0] : source);
        if (e != null) fail(e);
    }

    /** Replace the program with the one a complete response holds. */
    void set(String message) {
        responded = !message.isEmpty();
        load(ResponseContent.program(message));
    }

    private void load(String written) {
        generation++;
        parsed.reset();
        parsed.append(written, 0);
        parsed.finish();
        held.reset();
        holding = null;
        String source = parsed.source().toString();
        response = null;
        pendingPatches.clear();
        parser = null;
        pending = null;
        inline = null;
        streaming = false;
        text.setLength(0);
        text.append(written);
        textCache = written;
        sourceCache = source;
        shownCache = null;
        failure = null;
        result = null;
        actionProbe = null;
        tailActionProbe = null;
        inputProbe = null;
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
        var tokens = LangSyntax.tokenize(source);
        int last = tokens.size() - 1;
        while (last >= 0 && (tokens.kind(last) == LangSyntax.Token.EOF || tokens.kind(last) == LangSyntax.Token.Newline)) last--;
        String action = "@ToAssistant(\"" + marker + "\")";
        if (last >= 0 && (tokens.kind(last) == LangSyntax.Token.Ident || tokens.kind(last) == LangSyntax.Token.Type)
                && source.endsWith(tokens.text(last)))
            return source.substring(0, source.length() - tokens.text(last).length()) + action;
        boolean separated = last < 0 || tokens.kind(last) == LangSyntax.Token.Comma || tokens.kind(last) == LangSyntax.Token.LParen;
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
        String[] merged = {null};
        RuntimeException e = attempt(() -> merged[0] = merge(text(), patch));
        if (e != null) fail(e);
        else {
            patched(merged[0]);
            load(merged[0]);
        }
    }

    /**
     * A merged program is the response from now on, as when a react-lang host renders the text
     * mergeStatements returns. A patch that deletes every statement, such as {@code root = null}
     * on a one-statement program, leaves no text, so there is nothing to report as unparsed (§7, §8.2).
     */
    private void patched(String merged) {
        responded = !merged.isEmpty();
    }

    private String merge(String source, String patch) {
        // §7 and editing/006 keep orphans on ordinary edits without "root".
        // Extend pruning only when replacing the §2.2 fallback entry itself.
        var current = streaming ? parse(ParserText.of(source)) : result;
        String entryId = "root";
        if (current != null && current.getHasRoot() && current.getMeta().getErrors().stream()
                .anyMatch(error -> error.getCode() == OpenUIErrorCode.NoRoot)) {
            var entry = current.evaluateRoot(new EvaluationContext());
            if (entry != null && entry.getStatementId() != null) {
                // An empty base normalizes fences and skips incomplete patch statements.
                var edits = Definitions.of(MergeKt.mergeStatements("", ParserText.of(patch), "root"));
                if (!edits.defines("root") && edits.defines(entry.getStatementId()))
                    entryId = entry.getStatementId();
            }
        }
        // §7: the merge reads both texts as the parser does, multi-line ternaries included.
        return MergeKt.mergeStatements(ParserText.of(source), ParserText.of(patch), entryId);
    }

    /** What is unfinished in {@code root}, the evaluation of the current result. */
    Safety trackTruncation(OpenUIElement root, EvaluationContext context) {
        if (root == null) return Safety.NONE;
        var safety = new Safety();
        if (streaming) {
            // OpenUIElement.partial applies to the whole evaluation. The probe marks just the open
            // Input, so references and identical sibling fields resolve independently.
            if (inputProbe != null) probe(root, context, inputProbe, safety);
            int frame = generation;
            safety.settling(() -> settledStrings(root, context, frame));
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
        String tail = source().stripTrailing();
        // A pending escape (including a partial Unicode escape) must not eat the marker.
        String source = tail + "0000" + marker;
        var tokens = LangSyntax.tokenize(source);
        int last = tokens.size() - 1;
        while (last >= 0 && (tokens.kind(last) == LangSyntax.Token.EOF || tokens.kind(last) == LangSyntax.Token.Newline)) last--;
        return last >= 0 && tokens.kind(last) == LangSyntax.Token.Str && tokens.string(last).endsWith(marker) ? parse(source) : null;
    }

    /**
     * While streaming, the strings of {@code root} that no later text can change, or null when every
     * string is settled. The shown text is probed with a marker where it could still grow: inside the
     * string it leaves open, or after its last operand as {@code + "marker"}, since a closed string can
     * still be joined to more until its argument ends. Slots {@link HeldValues} holds get the marker too,
     * since they wait on a statement still arriving. A string whose probe value is unchanged is settled.
     * A string the probe cannot pair with its own, because the marker changed the shape around it, is
     * not, so the answer errs towards waiting. Runs only when a component asks, at most once a frame.
     */
    private Set<String> settledStrings(OpenUIElement root, EvaluationContext context, int frame) {
        Set<String> settled = Collections.newSetFromMap(new IdentityHashMap<>());
        if (frame != generation || failure != null || !streaming || result == null) return settled;
        var marks = held.apply(parsed.source(), shown, scanner, marker);
        String base = marks != null ? marks.text() : shown();
        String grown = grow(base);
        if (grown == null && marks == null) return null;
        String text = grown != null ? grown : base;
        RuntimeException e = attempt(() -> {
            var probe = LanguageRules.apply(library, text, library.stream().set(text, false), true);
            var marked = probe.evaluateRoot(probeContext(context, probe));
            settle(root, marked, Collections.newSetFromMap(new IdentityHashMap<>()), settled);
        });
        if (e != null) settled.clear();
        return settled;
    }

    /** {@code base} with the marker where the stream could still extend a string, or null when nothing can grow. */
    private String grow(String base) {
        var check = new TailScanner(library);
        check.append(base);
        if (check.inScript()) return null;
        if (check.quote() != 0) return base + marker;
        var tokens = LangSyntax.tokenize(base);
        int last = tokens.size() - 1;
        while (last >= 0 && (tokens.kind(last) == LangSyntax.Token.EOF || tokens.kind(last) == LangSyntax.Token.Newline)) last--;
        if (last < 0 || closesLiteral(tokens, last)) return null;
        boolean operand = switch (tokens.kind(last)) {
            case Str, Num, Ident, Type, StateVar, RParen, RBrack, RBrace, True, False, Null -> true;
            default -> false;
        };
        // A line comment would swallow the marker. A line break keeps a bracketed value open, and
        // ends a statement at the top level, as the parser reads it.
        return base + (check.inComment() ? "\n" : " ") + (operand ? "+ " : "") + "\"" + marker + "\"";
    }

    /**
     * Whether token {@code last} closes a component call, a list or an object. Joined to more, such
     * a value never becomes a string that already reached a component, so the strings in it have
     * settled. A group, a function call or an index can still be part of a string being joined.
     */
    private static boolean closesLiteral(LangSyntax.Tokens tokens, int last) {
        var close = tokens.kind(last);
        if (close != LangSyntax.Token.RParen && close != LangSyntax.Token.RBrack && close != LangSyntax.Token.RBrace) return false;
        int depth = 0;
        for (int i = last; i >= 0; i--) {
            switch (tokens.kind(i)) {
                case RParen, RBrack, RBrace -> depth++;
                case LParen, LBrack, LBrace -> {
                    if (--depth > 0) continue;
                    var before = i > 0 ? tokens.kind(i - 1) : LangSyntax.Token.Newline;
                    return switch (tokens.kind(i)) {
                        case LParen -> before == LangSyntax.Token.Type;
                        case LBrace -> true;
                        default -> switch (before) {
                            case Str, Num, Ident, Type, StateVar, RParen, RBrack, RBrace, True, False, Null -> false;
                            default -> true;
                        };
                    };
                }
                default -> { }
            }
        }
        return false;
    }

    private void settle(OpenUIValue original, OpenUIValue marked, Set<OpenUIValue> seen, Set<String> settled) {
        if (original == null || marked == null || !seen.add(marked)) return;
        if (original instanceof OpenUIValue.Str a && marked instanceof OpenUIValue.Str b) {
            if (a.getValue().equals(b.getValue())) settled.add(a.getValue());
        } else if (original instanceof OpenUIElement a && marked instanceof OpenUIElement b) {
            if (a.getTypeName().equals(b.getTypeName())) settle(a.getProps(), b.getProps(), seen, settled);
        } else if (original instanceof OpenUIObject a && marked instanceof OpenUIObject b) {
            for (String name : a.getKeys()) settle(a.get(name), b.get(name), seen, settled);
        } else if (original instanceof OpenUIArray a && marked instanceof OpenUIArray b) {
            for (int i = 0; i < Math.min(a.getItems().size(), b.getItems().size()); i++) {
                settle(a.getItems().get(i), b.getItems().get(i), seen, settled);
            }
        }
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
                    LangSyntax.walk(set.getValueAst(), node -> {
                        if (node instanceof AstNode.Str str && str.getValue().contains(marker)) safety.markUnsafe(a);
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
