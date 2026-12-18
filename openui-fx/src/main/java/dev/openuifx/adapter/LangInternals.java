package dev.openuifx.adapter;

import com.openui.lang.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
 *
 * <p>Every method first checks, once per class loader, that the openui-lang on the class path has
 * each member listed in {@link #MEMBERS}. A host that resolves another version, for example
 * through a newer transitive dependency, gets one {@link IllegalStateException} naming the
 * required and found versions and the missing members, instead of a {@link NoSuchMethodError}
 * deep in a frame.
 */
public final class LangInternals {
    private LangInternals() {}

    /** The openui-lang release every member read here was checked against. */
    static final String REQUIRED_VERSION = "1.3.0";

    private static final String SUFFIX = "$com_openui_openui_lang";
    private static final String LANG = "com.openui.lang.";
    private static final Pattern JAR_VERSION = Pattern.compile("openui-lang-([0-9][^/\\\\]*?)\\.jar$");

    /** A member this class reads: a method, field or constructor ({@code <init>}) of an openui-lang class. */
    record Member(String owner, String name, String... parameters) {
        @Override public String toString() {
            String type = owner.replace('$', '.');
            return name.equals("<init>") ? "new " + type + "(" + String.join(", ", simple(parameters)) + ")"
                    : parameters == null ? type + "." + name
                    : type + "." + name + "(" + String.join(", ", simple(parameters)) + ")";
        }

        private static List<String> simple(String[] names) {
            var out = new ArrayList<String>();
            for (String n : names) out.add(n.substring(n.lastIndexOf('.') + 1).replace('$', '.'));
            return out;
        }
    }

    private static Member method(String owner, String name, String... parameters) {
        return new Member(LANG + owner, name, qualify(parameters));
    }

    private static Member field(String owner, String name) { return new Member(LANG + owner, name, (String[]) null); }

    private static Member constructor(String owner, String... parameters) {
        return new Member(LANG + owner, "<init>", qualify(parameters));
    }

    private static String[] qualify(String[] parameters) {
        var out = new String[parameters.length];
        for (int i = 0; i < parameters.length; i++)
            out[i] = parameters[i].contains(".") || parameters[i].equals("boolean") ? parameters[i] : LANG + parameters[i];
        return out;
    }

    /** Every openui-lang member the methods below use that is not public API. */
    static final List<Member> MEMBERS = List.of(
            method("Library", "getSchema" + SUFFIX),
            method("Library", "getFunctions" + SUFFIX),
            method("Library", "getFunctionSchemas" + SUFFIX),
            method("Library", "getActionSchemas" + SUFFIX),
            method("Library", "getParamMap" + SUFFIX),
            method("Library", "getEnrich" + SUFFIX),
            field("ParserPreprocess", "INSTANCE"),
            method("ParserPreprocess", "preprocess", "java.lang.String"),
            method("ParseResult", "getProgram" + SUFFIX),
            constructor("ParseResult", "Library", "kotlin.jvm.functions.Function0"),
            field("Program", "library"),
            field("Program", "root"),
            field("Program", "meta"),
            field("Program", "stateDeclarations"),
            field("Program", "queryStatements"),
            field("Program", "mutationStatements"),
            constructor("Program", "Library", "Lowered", "AstNode", "Meta", "OpenUIObject", "java.util.List", "java.util.List"),
            constructor("Lowered$Value", "OpenUIValue"),
            field("Lowered$Value", "pv"),
            constructor("OpenUIElement", "java.lang.String", "OpenUIObject", "java.lang.String", "java.lang.String", "boolean", "boolean"),
            field("AstData", "INSTANCE"),
            method("AstData", "toData", "AstNode"),
            field("JsCoercion", "INSTANCE"),
            method("JsCoercion", "typeOf", "OpenUIValue"),
            constructor("MaterializeCtx", "java.util.Map", "ParamMap", "boolean", "java.util.Set", "EnrichErrors"),
            method("AstNode$Comp", "getMappedKeys" + SUFFIX),
            method("AstNode$Comp", "getMappedValues" + SUFFIX));

    /**
     * The message to fail with when {@code loader} lacks any of {@code members}, or null.
     *
     * @param members the members to look up
     * @param loader  the class loader that resolves openui-lang
     */
    static String incompatibility(List<Member> members, ClassLoader loader) {
        var missing = new ArrayList<String>();
        for (Member member : members)
            if (!present(member, loader)) missing.add(member.toString());
        if (missing.isEmpty()) return null;
        return "OpenUI/FX needs com.openui:openui-lang " + REQUIRED_VERSION + ", but the class path has "
                + foundVersion(loader) + ". It reads openui-lang internals that this version lacks: "
                + String.join(", ", missing) + ". Pin com.openui:openui-lang:" + REQUIRED_VERSION
                + " in your build, for example with a Gradle strict version or a Maven dependencyManagement entry.";
    }

    private static boolean present(Member member, ClassLoader loader) {
        try {
            Class<?> owner = Class.forName(member.owner(), false, loader);
            if (member.parameters() == null) {
                owner.getField(member.name());
                return true;
            }
            var types = new Class<?>[member.parameters().length];
            for (int i = 0; i < types.length; i++) {
                String p = member.parameters()[i];
                types[i] = p.equals("boolean") ? boolean.class : Class.forName(p, false, loader);
            }
            if (member.name().equals("<init>")) owner.getConstructor(types);
            else owner.getMethod(member.name(), types);
            return true;
        } catch (ClassNotFoundException | NoSuchMethodException | NoSuchFieldException | LinkageError e) {
            return false;
        }
    }

    /**
     * The openui-lang version {@code loader} resolves, from the package's implementation version
     * or the jar's file name, as in {@code "openui-lang 1.4.0 (…/openui-lang-1.4.0.jar)"}.
     */
    static String foundVersion(ClassLoader loader) {
        Class<?> library;
        try {
            library = Class.forName(LANG + "Library", false, loader);
        } catch (ClassNotFoundException | LinkageError e) {
            return "no openui-lang";
        }
        String version = library.getPackage() == null ? null : library.getPackage().getImplementationVersion();
        String location = null;
        try {
            var source = library.getProtectionDomain().getCodeSource();
            if (source != null && source.getLocation() != null) location = source.getLocation().getPath();
        } catch (SecurityException ignored) {
            // No location to report.
        }
        if (version == null && location != null) {
            Matcher m = JAR_VERSION.matcher(location);
            if (m.find()) version = m.group(1);
        }
        String found = "openui-lang " + (version == null ? "of an unknown version" : version);
        return location == null ? found : found + " (" + location + ")";
    }

    /** Why the loaded openui-lang cannot be used, or null when it has every member. */
    private static final String INCOMPATIBLE = incompatibility(MEMBERS, LangInternals.class.getClassLoader());

    private static void requireCompatible() {
        if (INCOMPATIBLE != null) throw new IllegalStateException(INCOMPATIBLE);
    }

    /** The JSON schema the library was built from, with its {@code $defs}. */
    static OpenUIObject schema(Library library) {
        requireCompatible();
        return library.getSchema$com_openui_openui_lang();
    }

    /** Implementations of the library's custom functions, needed to rebuild it from a spec. */
    static Map<String, OpenUIFunctionImpl> functions(Library library) {
        requireCompatible();
        return library.getFunctions$com_openui_openui_lang();
    }

    /** Schemas of the library's custom functions, keyed by name, or null. */
    public static OpenUIObject functionSchemas(Library library) {
        requireCompatible();
        return library.getFunctionSchemas$com_openui_openui_lang();
    }

    /** Schemas of the library's custom actions, keyed by name, or null. */
    public static OpenUIObject actionSchemas(Library library) {
        requireCompatible();
        return library.getActionSchemas$com_openui_openui_lang();
    }

    /**
     * The program text the parser reads: fenced blocks extracted with {@code openui-js} scripts
     * skipped, comments stripped and the result trimmed (§1.2). {@code ParserPreprocess} is a
     * module-internal object, like the lexer the adapter tokenizes with.
     */
    static String preprocess(String text) {
        requireCompatible();
        return ParserPreprocess.INSTANCE.preprocess(text);
    }

    /** The lowered program a parse result evaluates. */
    static com.openui.lang.Program program(ParseResult result) {
        requireCompatible();
        return result.getProgram$com_openui_openui_lang();
    }

    /** The library a parse result was parsed with. */
    static Library library(ParseResult result) {
        requireCompatible();
        return program(result).library;
    }

    /** The parse result's root when it is a static value, such as a fully literal element, or null. */
    static OpenUIValue staticRoot(ParseResult result) {
        requireCompatible();
        return program(result).root instanceof Lowered.Value value ? value.pv : null;
    }

    /** {@code result} with {@code root} as its static root, and everything else unchanged. */
    static ParseResult withRoot(ParseResult result, OpenUIElement root) {
        requireCompatible();
        var p = program(result);
        var lowered = new Lowered.Value(root);
        return new ParseResult(p.library, () -> new com.openui.lang.Program(p.library, lowered, null, p.meta,
                p.stateDeclarations, p.queryStatements, p.mutationStatements));
    }

    /** {@code element} with {@code props} in place of its own. */
    static OpenUIElement withProps(OpenUIElement element, OpenUIObject props) {
        requireCompatible();
        return new OpenUIElement(element.getTypeName(), props, element.getStatementId(), element.getComponentId(),
                element.getPartial(), element.getHasDynamicProps());
    }

    /**
     * The value an expression holds as plain data, as lang-core's {@code astToData} gives it.
     *
     * @param expression a syntax tree, such as an {@code @Set} step's value
     * @return the data
     */
    public static OpenUIValue toData(AstNode expression) {
        requireCompatible();
        return AstData.INSTANCE.toData(expression);
    }

    /**
     * JavaScript's {@code typeof} for a value.
     *
     * @param value the value
     * @return {@code "object"}, {@code "string"}, {@code "number"} or another {@code typeof} name
     */
    public static String typeOf(OpenUIValue value) {
        requireCompatible();
        return JsCoercion.INSTANCE.typeOf(value);
    }

    /**
     * A lowering context like the one the parser builds for a parse of {@code symbols}: the library's
     * props and error hints, and {@code unreached} to remove each statement from as it is reached.
     */
    static MaterializeCtx loweringContext(Library library, Map<String, AstNode> symbols, boolean partial,
                                          Set<String> unreached) {
        requireCompatible();
        return new MaterializeCtx(symbols, library.getParamMap$com_openui_openui_lang(), partial, unreached,
                library.getEnrich$com_openui_openui_lang());
    }

    /** Prop names a materialized call mapped its arguments to, or null before mapping. */
    static String[] mappedKeys(AstNode.Comp call) {
        requireCompatible();
        return call.getMappedKeys$com_openui_openui_lang();
    }

    /** Argument nodes in the order of {@link #mappedKeys}. */
    static AstNode[] mappedValues(AstNode.Comp call) {
        requireCompatible();
        return call.getMappedValues$com_openui_openui_lang();
    }
}
