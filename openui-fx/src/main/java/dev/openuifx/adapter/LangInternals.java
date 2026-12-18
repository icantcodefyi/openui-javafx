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
 *
 * <p>The internal members it reads, and who needs them:
 * <ul>
 *   <li>{@code Library.schema}: {@link Catalog} and {@link Diagnostics} read the JSON schema and its
 *       {@code $defs}.</li>
 *   <li>{@code Library.functions}: {@link Catalog} rebuilds a library from an adapted spec and must
 *       pass the custom function implementations along.</li>
 *   <li>{@code Library.functionSchemas} and {@code Library.actionSchemas}: {@code OpenUISerializer}
 *       needs the names of custom functions and actions, and each action's parameter order, to
 *       write calls back as source.</li>
 *   <li>{@code ParseResult.program}: {@link LanguageRules}, {@link InlineTail} and
 *       {@link PendingSlots} read and rebuild the lowered program.</li>
 *   <li>{@code AstNode.Comp.mappedKeys} and {@code mappedValues}: {@link PendingSlots} finds the
 *       argument behind a prop to see whether a slot is still waiting on a later statement.</li>
 * </ul>
 *
 * <p>When it can go: openui-lang would need public, documented accessors for the same data: a
 * library's schema, function implementations, function schemas and action schemas; the lowered
 * program of a parse result; and the prop each argument of a component call was mapped to. With
 * those, each method here becomes a direct call and this class can be deleted.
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
