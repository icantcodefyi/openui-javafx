package dev.openuifx.adapter;

import com.openui.lang.*;

import java.util.Map;

/**
 * The only use of openui-lang's module-internal members. Kotlin compiles {@code internal}
 * members to public JVM methods with a {@code $com_openui_openui_lang} suffix; Java can call
 * them, but they are not API and may change in any release of the pinned 1.3.0 artifact.
 * openui-lang 1.3.0 has no public way to read a library's schema, its function and action
 * schemas, the lowered program behind a parse result, or the props a call mapped its
 * arguments to, and the renderer needs each of them, so they are read here and nowhere else.
 * {@code LangInternalsBoundaryTest} fails if any other source file uses them. Not part of
 * OpenUI/FX's API.
 */
public final class LangInternals {
    private LangInternals() {}

    /** The JSON schema the library was built from, with its {@code $defs}. */
    static OpenUIObject schema(Library library) { return library.getSchema$com_openui_openui_lang(); }

    /** Implementations of the library's custom functions, needed to rebuild it from a spec. */
    static Map<String, OpenUIFunctionImpl> functions(Library library) {
        return library.getFunctions$com_openui_openui_lang();
    }

    /** Schemas of the library's custom functions, keyed by name, or null. */
    public static OpenUIObject functionSchemas(Library library) {
        return library.getFunctionSchemas$com_openui_openui_lang();
    }

    /** Schemas of the library's custom actions, keyed by name, or null. */
    public static OpenUIObject actionSchemas(Library library) {
        return library.getActionSchemas$com_openui_openui_lang();
    }

    /**
     * The program text the parser reads: fenced blocks extracted with {@code openui-js} scripts
     * skipped, comments stripped and the result trimmed (§1.2). {@code ParserPreprocess} is a
     * module-internal object, like the lexer the adapter tokenizes with.
     */
    static String preprocess(String text) { return ParserPreprocess.INSTANCE.preprocess(text); }

    /** The lowered program a parse result evaluates. */
    static com.openui.lang.Program program(ParseResult result) {
        return result.getProgram$com_openui_openui_lang();
    }

    /** Prop names a materialized call mapped its arguments to, or null before mapping. */
    static String[] mappedKeys(AstNode.Comp call) { return call.getMappedKeys$com_openui_openui_lang(); }

    /** Argument nodes in the order of {@link #mappedKeys}. */
    static AstNode[] mappedValues(AstNode.Comp call) { return call.getMappedValues$com_openui_openui_lang(); }
}
