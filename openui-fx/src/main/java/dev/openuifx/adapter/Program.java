package dev.openuifx.adapter;

import com.openui.lang.*;
import java.util.Map;

/** Single-owner incremental parser. Only the live tail uses pending-statement semantics. */
public final class Program {
    private final Library library;
    private final StringBuilder text = new StringBuilder();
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
        if (streaming) set(text.toString());
    }

    void set(String source) {
        parser = null;
        streaming = false;
        text.setLength(0);
        text.append(source);
        result = library.parse(source);
    }

    void patch(String patch) { set(MergeKt.mergeStatements(text(), patch, "root")); }
}
