package dev.openuifx.adapter;

import com.openui.lang.*;
import java.util.*;

/** Test-only access to the package-private parser lifecycle and fixture projection. */
public class CoreProbe {
    private Program program;
    private Library library;
    protected ParseResult result;

    protected CoreProbe(String spec) { library(Program.library(spec)); }

    protected void library(Library library) {
        this.library = Catalog.forRenderer(library);
        program = new Program(this.library);
    }

    /** From here on, a stream parses every prefix as lang-core does, without the tail the view holds back. */
    protected void parseEveryPrefix() { program = new Program(library, false); }
    protected void parse(String source) { program.set(source); result = program.result(); }
    protected void push(String delta) { program.push(delta); result = program.result(); }
    protected void finish() { program.finish(); result = program.result(); }
    protected Meta meta() { return result.getMeta(); }
    protected List<OpenUIError> errors() { return meta().getErrors(); }
    protected OpenUIError error() { return errors().get(0); }
    protected List<String> codes() { return errors().stream().map(e -> e.getCode().getWire()).toList(); }
    protected OpenUIElement root() { return result.evaluateRoot(new EvaluationContext(result.getStateDeclarations(), Map.of(), Map.of(), e -> kotlin.Unit.INSTANCE, null)); }
    protected Object prop(String key) { return new Canonical(result).summarize(root().getProps().get(key)); }
    protected List<?> children() { return (List<?>) prop("children"); }
    protected static OpenUIValue value(Object o) { return Values.of(o); }
    protected static Object unwrap(OpenUIValue o) { return Values.unwrap(o); }
    protected static long interactions() throws Exception {
        try (var paths = Fixtures.folders()) {
            return paths.filter(p -> java.nio.file.Files.exists(p.resolve("interactions.json"))).count();
        }
    }

    protected static void clearAbsentError(Runnable invalidate) {
        var session = new Session(Fixtures.LIBRARY, new dev.openuifx.api.ComponentRegistry(), invalidate, e -> {});
        new Fields("form", session).clear("x");
    }
}
