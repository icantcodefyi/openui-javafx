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
 * any release after 1.3.0, the one it is tested with. {@link LangSyntax} holds the lexer, statement and
 * syntax-tree types, and {@link LanguageRules} rebuilds lowered programs; nothing else uses
 * a module-internal declaration, and {@code LangInternalsBoundaryTest} fails if another source
 * file does. Not part of OpenUI/FX's API: the public methods serve {@code dev.openuifx} classes
 * in another package.
 *
 * <p>What it still reads, and why there is no public route in 1.3.0:
 * <ul>
 *   <li>{@code Library.schema}: {@link Catalog} and {@link Diagnostics} read the JSON schema and its
 *       {@code $defs}. The custom function and action schemas are its {@code functions} and
 *       {@code actions} sections, so {@link #functionSchemas} and {@link #actionSchemas} read them
 *       from it rather than from members of their own.</li>
 *   <li>{@code Library.functions}: {@link Catalog} rebuilds a library from an adapted spec and must
 *       pass the custom function implementations along.</li>
 *   <li>{@code ParserPreprocess.preprocess}: the adapter reads a streaming tail as the parser
 *       will (§1.2).</li>
 *   <li>{@code ParseResult.program} and the {@code Program} fields: {@link InlineTail} splices a new
 *       root into the lowered program through {@link #staticRoot} and {@link #withRoot}, and
 *       {@link LanguageRules} reads and rebuilds it.</li>
 *   <li>The internal constructors of {@code ParseResult}, {@code Program}, {@code Lowered.Value} and
 *       {@code OpenUIElement}: {@link #withRoot} and {@link #withProps}.</li>
 *   <li>{@code AstData.toData}: {@code OpenUISerializer} writes an {@code @Set} value back as
 *       source. The plan's public {@code toJson()} carries the same data, but reading it back
 *       with {@code fromJson} stops at 128 levels, which a value of 42 nested objects already
 *       passes, so that route would fail where this one does not.</li>
 *   <li>{@code AstNode.Comp.mappedKeys} and {@code mappedValues}: {@link LanguageRules} rebuilds a
 *       lowered call with the props its arguments were mapped to.</li>
 *   <li>{@code Library.paramMap} and {@code Library.enrich}: {@link LanguageRules} checks a component
 *       call in a computed array as the parser checks it in a value position, through
 *       {@link #loweringContext}.</li>
 * </ul>
 *
 * <p>When it can go: openui-lang would need public, documented accessors for the same data: a
 * library's schema and function implementations, the lowered program of a parse result, an
 * {@code @Set} value as node data, and the prop each argument of a component call was mapped to.
 * <a href="https://github.com/thesysdev/openui/issues/2018">openui#2018</a> asks for them. With
 * those, each method here becomes a direct call and this class can be deleted.
 *
 * <p>{@link #MEMBERS} lists every internal member this class, {@link LangSyntax} and
 * {@link LanguageRules} use. Each method here, and each entry point of those two classes, first
 * checks once per class loader that the openui-lang on the class path has all of them. A host
 * that resolves another version, for example through a newer transitive dependency, gets one
 * {@link IllegalStateException} naming the required and found versions and the missing members,
 * instead of a {@link NoSuchMethodError} or {@link NoClassDefFoundError} deep in a frame.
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

    private static final Map<String, Class<?>> PRIMITIVES = Map.of("boolean", boolean.class, "int", int.class);

    private static String[] qualify(String[] parameters) {
        var out = new String[parameters.length];
        for (int i = 0; i < parameters.length; i++)
            out[i] = parameters[i].contains(".") || PRIMITIVES.containsKey(parameters[i]) ? parameters[i] : LANG + parameters[i];
        return out;
    }

    /**
     * Every module-internal openui-lang member that this class, {@link LangSyntax} and
     * {@link LanguageRules} use, in the order of their owners' names. {@code LangInternalsGuardTest}
     * reads the compiled adapter and fails if this list misses a member it uses or names one it no
     * longer does.
     */
    static final List<Member> MEMBERS = List.of(
            field("Ast", "INSTANCE"), method("Ast", "walk", "AstNode", "kotlin.jvm.functions.Function1"),
            field("AstData", "INSTANCE"), method("AstData", "toData", "AstNode"),
            constructor("AstNode$Arr", "AstNode[]", "boolean"),
            constructor("AstNode$Assign", "java.lang.String", "AstNode", "boolean"),
            constructor("AstNode$BinOp", "BinaryOperator", "AstNode", "AstNode", "boolean"),
            constructor("AstNode$Comp", "java.lang.String", "AstNode[]", "java.lang.String[]", "AstNode[]", "boolean",
                    "java.lang.String", "boolean"),
            method("AstNode$Comp", "getMappedKeys" + SUFFIX), method("AstNode$Comp", "getMappedValues" + SUFFIX),
            constructor("AstNode$Index", "AstNode", "AstNode", "boolean"),
            constructor("AstNode$Member", "AstNode", "java.lang.String", "boolean"), constructor("AstNode$Null"),
            constructor("AstNode$Obj", "java.lang.String[]", "AstNode[]", "boolean"),
            constructor("AstNode$Ref", "java.lang.String"), constructor("AstNode$Str", "java.lang.String"),
            constructor("AstNode$Ternary", "AstNode", "AstNode", "AstNode", "boolean"),
            constructor("AstNode$UnaryOp", "UnaryOperator", "AstNode", "boolean"),
            constructor("AstNode$Value", "OpenUIValue"),
            field("Builtins", "INSTANCE"), method("Builtins", "getCALLS"),
            method("Builtins", "isBuiltin", "java.lang.String"),
            method("Builtins", "isBuiltinFunction", "java.lang.String"),
            method("Builtins", "isReservedCall", "java.lang.String"), method("Builtins", "isStep", "java.lang.String"),
            constructor("LArr", "Lowered[]"), field("LArr", "items"),
            constructor("LElement", "java.lang.String", "LObj", "java.lang.String", "java.lang.String", "boolean"),
            field("LElement", "componentId"), field("LElement", "partial"), field("LElement", "props"),
            field("LElement", "statementId"), field("LElement", "typeName"),
            constructor("LObj", "java.lang.String[]", "Lowered[]"), field("LObj", "keys"), field("LObj", "values"),
            field("Lexer", "INSTANCE"), method("Lexer", "tokenize", "java.lang.CharSequence"),
            method("Library", "getEnrich" + SUFFIX), method("Library", "getFunctions" + SUFFIX),
            method("Library", "getParamMap" + SUFFIX), method("Library", "getSchema" + SUFFIX),
            constructor("Lowered$Expr", "AstNode"), field("Lowered$Expr", "ast"),
            constructor("Lowered$Value", "OpenUIValue"), field("Lowered$Value", "pv"),
            field("Materialize", "INSTANCE"),
            method("Materialize", "materializeValue", "AstNode", "MaterializeCtx", "int", "java.lang.String"),
            constructor("MaterializeCtx", "java.util.Map", "ParamMap", "boolean", "java.util.Set", "EnrichErrors"),
            field("MaterializeCtx", "currentStatementId"), field("MaterializeCtx", "errors"),
            constructor("OpenUIElement", "java.lang.String", "OpenUIObject", "java.lang.String", "java.lang.String", "boolean",
                    "boolean"),
            constructor("ParseResult", "Library", "kotlin.jvm.functions.Function0"),
            method("ParseResult", "getProgram" + SUFFIX),
            field("Parser", "INSTANCE"),
            method("Parser", "buildResult", "java.util.LinkedHashMap", "boolean", "int", "Library", "PartialRef"),
            method("Parser", "isComponentCall", "AstNode"), method("Parser", "parseStatement", "RawStmt"),
            field("ParserPreprocess", "INSTANCE"),
            method("ParserPreprocess", "isStatementStart", "java.lang.CharSequence"),
            method("ParserPreprocess", "preprocess", "java.lang.String"),
            constructor("PartialRef", "java.lang.String", "java.util.Set"),
            constructor("Program", "Library", "Lowered", "AstNode", "Meta", "OpenUIObject", "java.util.List", "java.util.List"),
            field("Program", "library"), field("Program", "meta"), field("Program", "mutationStatements"),
            field("Program", "queryStatements"), field("Program", "root"), field("Program", "rootExpression"),
            field("Program", "stateDeclarations"),
            constructor("RawStmt", "java.lang.String", "TokenKind", "TokenList", "int", "int"), field("RawStmt", "end"),
            field("RawStmt", "id"), field("RawStmt", "idKind"), field("RawStmt", "start"), field("RawStmt", "tokens"),
            field("Statement$Kind", "Value"),
            constructor("Statement", "Statement$Kind", "java.lang.String", "AstNode", "boolean"),
            field("Statement", "expr"), field("Statement", "id"), field("Statement", "kind"),
            field("Statement", "tooDeep"),
            field("Statements$Closed", "text"), field("Statements$Closed", "wasIncomplete"),
            field("Statements", "INSTANCE"), method("Statements", "autoClose", "java.lang.String"),
            method("Statements", "split", "TokenList"),
            field("TokenKind", "LParen"), field("TokenKind", "RParen"), field("TokenKind", "Type"),
            method("TokenKind", "name"), method("TokenKind", "ordinal"), method("TokenKind", "values"),
            constructor("TokenList", "int"), method("TokenList", "add", "TokenKind", "java.lang.Object", "int"),
            method("TokenList", "getSize"), method("TokenList", "kind", "int"), method("TokenList", "start", "int"),
            method("TokenList", "text", "int"), method("TokenList", "value", "int"),
            method("TokenList", "valueString", "int"));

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
            for (int i = 0; i < types.length; i++) types[i] = type(member.parameters()[i], loader);
            if (member.name().equals("<init>")) owner.getConstructor(types);
            else owner.getMethod(member.name(), types);
            return true;
        } catch (ClassNotFoundException | NoSuchMethodException | NoSuchFieldException | LinkageError e) {
            return false;
        }
    }

    /** The class a parameter names: a primitive, a class or, with {@code []}, an array of one. */
    private static Class<?> type(String name, ClassLoader loader) throws ClassNotFoundException {
        if (name.endsWith("[]")) return type(name.substring(0, name.length() - 2), loader).arrayType();
        Class<?> primitive = PRIMITIVES.get(name);
        return primitive != null ? primitive : Class.forName(name, false, loader);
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

    /** Whether the loaded openui-lang has every member in {@link #MEMBERS}. */
    static boolean compatible() { return INCOMPATIBLE == null; }

    /**
     * Throws the one message that names the required and found versions when the loaded openui-lang
     * lacks a member in {@link #MEMBERS}. Every method here, and each entry point of
     * {@link LangSyntax} and {@link LanguageRules}, calls it before its first internal use.
     */
    static void requireCompatible() {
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

    /**
     * Schemas of the library's custom functions, keyed by name in declaration order, or null: the
     * schema's {@code functions} section, which is what {@code Library.fromSpec} keeps for them.
     */
    public static OpenUIObject functionSchemas(Library library) { return section(library, "functions"); }

    /** Schemas of the library's custom actions, keyed by name in declaration order, or null: the schema's {@code actions} section. */
    public static OpenUIObject actionSchemas(Library library) { return section(library, "actions"); }

    private static OpenUIObject section(Library library, String name) {
        OpenUIObject schema = schema(library);
        return schema != null && schema.get(name) instanceof OpenUIObject section ? section : null;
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
