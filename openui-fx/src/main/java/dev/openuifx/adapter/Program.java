package dev.openuifx.adapter;

import com.openui.lang.*;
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

    /**
     * Whether {@code value} came from a string literal that the source ended inside, such
     * as a URL cut off mid-way. The parser closes such a literal and keeps its partial text.
     */
    boolean truncated(String value) {
        if (streaming || result == null || !result.getMeta().getIncomplete()) return false;
        String source = text().stripTrailing();
        return endsInside(source, '"', value) || endsInside(source, '\'', value);
    }

    private boolean endsInside(String source, char quote, String value) {
        int open = source.lastIndexOf(quote);
        while (open > 0 && source.charAt(open - 1) == '\\') open = source.lastIndexOf(quote, open - 1);
        if (open < 0) return false;
        // Let the parser decode the literal, so escapes read the same as in the program.
        var literal = library.parse("$tail = " + source.substring(open)).getStateDeclarations().get("$tail");
        if (!(literal instanceof OpenUIValue.Str string)) return false;
        String tail = string.getValue().stripTrailing();
        String whole = value.stripTrailing();
        if (whole.equals(tail)) return true;
        // In a concatenation the cut literal is only the end of the value.
        return !tail.isEmpty() && whole.endsWith(tail) && source.substring(0, open).stripTrailing().endsWith("+");
    }
}
