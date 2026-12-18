package dev.openuifx.adapter;

import com.openui.lang.*;

import java.util.Map;
import java.util.Set;

/**
 * The only use of openui-lang's module-internal members, and of its internal value and program
 * types outside the parser's syntax. Kotlin compiles {@code internal} members to public JVM
 * methods with a {@code $com_openui_openui_lang} suffix, and {@code internal} classes and
 * constructors to public JVM ones; Java can call them, but they are not API and may change in
 * any release of the pinned 1.3.0 artifact. {@link LangSyntax} holds the lexer, statement and
 * syntax-tree types, and {@link LanguageRules} rebuilds lowered programs; nothing else uses
 * a module-internal declaration.
 * openui-lang 1.3.0 has no public way to read a library's schema, its function and action
 * schemas, the lowered program behind a parse result, or the props a call mapped its
 * arguments to, and the renderer needs each of them, so they are read here and nowhere else.
 * {@code LangInternalsBoundaryTest} fails if any other source file uses them. Not part of
 * OpenUI/FX's API: the public methods serve {@code dev.openuifx} classes in another package.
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
 *   <li>{@code ParseResult.program}: {@link LanguageRules} reads and rebuilds the
 *       lowered program, {@link InlineTail} splices a new root into it through {@link #staticRoot}
 *       and {@link #withRoot}, and {@link PendingSlots} reads its library.</li>
 *   <li>The internal constructors of {@code ParseResult} and {@code OpenUIElement}:
 *       {@link #withRoot} and {@link #withProps}.</li>
 *   <li>{@code AstData.toData} and {@code JsCoercion.typeOf}: {@code OpenUISerializer} writes an
 *       {@code @Set} value back as source, and {@code OpenUIValues} names a value's JSON type.</li>
 *   <li>{@code AstNode.Comp.mappedKeys} and {@code mappedValues}: {@link PendingSlots} finds the
 *       argument behind a prop to see whether a slot is still waiting on a later statement.</li>
 *   <li>{@code Library.paramMap} and {@code Library.enrich}: {@link LanguageRules} checks a component
 *       call in a computed array as the parser checks it in a value position, through
 *       {@link #loweringContext}.</li>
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

    /** The library a parse result was parsed with. */
    static Library library(ParseResult result) { return program(result).library; }

    /** The parse result's root when it is a static value, such as a fully literal element, or null. */
    static OpenUIValue staticRoot(ParseResult result) {
        return program(result).root instanceof Lowered.Value value ? value.pv : null;
    }

    /** {@code result} with {@code root} as its static root, and everything else unchanged. */
    static ParseResult withRoot(ParseResult result, OpenUIElement root) {
        var p = program(result);
        var lowered = new Lowered.Value(root);
        return new ParseResult(p.library, () -> new com.openui.lang.Program(p.library, lowered, null, p.meta,
                p.stateDeclarations, p.queryStatements, p.mutationStatements));
    }

    /** {@code element} with {@code props} in place of its own. */
    static OpenUIElement withProps(OpenUIElement element, OpenUIObject props) {
        return new OpenUIElement(element.getTypeName(), props, element.getStatementId(), element.getComponentId(),
                element.getPartial(), element.getHasDynamicProps());
    }

    /**
     * The value an expression holds as plain data, as lang-core's {@code astToData} gives it.
     *
     * @param expression a syntax tree, such as an {@code @Set} step's value
     * @return the data
     */
    public static OpenUIValue toData(AstNode expression) { return AstData.INSTANCE.toData(expression); }

    /**
     * JavaScript's {@code typeof} for a value.
     *
     * @param value the value
     * @return {@code "object"}, {@code "string"}, {@code "number"} or another {@code typeof} name
     */
    public static String typeOf(OpenUIValue value) { return JsCoercion.INSTANCE.typeOf(value); }

    /**
     * A lowering context like the one the parser builds for a parse of {@code symbols}: the library's
     * props and error hints, and {@code unreached} to remove each statement from as it is reached.
     */
    static MaterializeCtx loweringContext(Library library, Map<String, AstNode> symbols, boolean partial,
                                          Set<String> unreached) {
        return new MaterializeCtx(symbols, library.getParamMap$com_openui_openui_lang(), partial, unreached,
                library.getEnrich$com_openui_openui_lang());
    }

    /** Prop names a materialized call mapped its arguments to, or null before mapping. */
    static String[] mappedKeys(AstNode.Comp call) { return call.getMappedKeys$com_openui_openui_lang(); }

    /** Argument nodes in the order of {@link #mappedKeys}. */
    static AstNode[] mappedValues(AstNode.Comp call) { return call.getMappedValues$com_openui_openui_lang(); }
}
