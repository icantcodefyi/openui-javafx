package dev.openuifx.adapter;

import com.openui.lang.AstNode;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * openui-lang's module-internal declarations are used only by {@link LangInternals},
 * {@link LangSyntax} and {@link LanguageRules}.
 *
 * <p>Kotlin compiles {@code internal} to public JVM classes, constructors and fields, and to
 * public methods with a {@code $com_openui_openui_lang} suffix, so Java code can use them without
 * a compile error. They are not API: any openui-lang release may change them, and a host that
 * resolves a different openui-lang than 1.3.0 would fail at run time, not at build time. The list
 * below is every internal declaration a Java file could name, read from the 1.3.0 sources jar
 * ({@code com.openui:openui-lang:1.3.0:sources}). The test checks the shipped code, every file under
 * a module's {@code src/main}. Tests may use internals to test them; they do not ship.
 */
class LangInternalsBoundaryTest {
    /** The only main source files that may use a module-internal declaration. */
    private static final Set<String> BOUNDARY = Set.of("LangInternals.java", "LangSyntax.java", "LanguageRules.java");

    /** Internal top-level classes, objects, enums and interfaces of openui-lang 1.3.0. */
    static final Set<String> INTERNAL_TYPES = Set.of(
            "ArrayView", "Ast", "AstData", "Builtins", "CallDef", "Checked", "ChunkedText", "EnrichErrors",
            "EvalEntry", "EvalScratch", "EvaluateProp", "EvaluateTree", "EvaluationBudget",
            "EvaluationBudgetExceeded", "Evaluator", "EvaluatorCalls", "ExpressionParser", "IncrementalPreprocess",
            "IntArrayList", "Invalid", "IssueSink", "JsCoercion", "JsSort", "LArr", "LElement", "LObj", "Lexer",
            "LocaleCompare", "Lowered", "LoweredObjectBuilder", "Materialize", "MaterializeCtx", "Merge",
            "ObjectBuilder", "OrderedEntries", "OrderedJson", "OwnProperties", "ParamMap", "Parser",
            "ParserPreprocess", "ParserSchema", "PartialRef", "Plans", "Program", "QueryCycleError",
            "QueryManager", "RawStmt", "RegExp", "RuleValidation", "SchemaValidation", "Scope",
            "SizeLimitExceeded", "Statement", "StatementLog", "Statements", "TokenKind", "TokenList",
            "ValueEquality", "Values", "WhatwgUrl");

    /** Public classes whose only constructors are internal. */
    static final Set<String> INTERNAL_CONSTRUCTORS = Set.of("ParseResult", "OpenUIElement",
            "OpenUIActionPlanValue", "ReactiveAssign", "QueryStatementInfo", "MutationStatementInfo", "StreamParser");

    /** {@code @JvmField internal} fields of public classes: {@code AstNode.lowered}, {@code AstNode.Comp.cid}, {@code OpenUIValue.lowered}. */
    private static final Pattern INTERNAL_FIELD = Pattern.compile("\\.\\s*(cid|lowered)\\b(?!\\s*\\()");

    /** Internal top-level functions and constants, through their file facades. */
    private static final Pattern INTERNAL_FACADE = Pattern.compile("\\b(DepthKt\\s*\\.\\s*(fits|appendBounded|concatBounded"
            + "|DEPTH_LIMIT_MESSAGE|SIZE_LIMIT_MESSAGE|MAX_EVALUATION_STEPS|MAX_EVALUATION_STRING_UNITS|WORK_LIMIT_MESSAGE"
            + "|STRING_BUDGET_MESSAGE)|OpenUIValueKt\\s*\\.\\s*(holdsAstData|getPv))\\b");

    private static final String SUFFIX = "$com_openui_" + "openui_lang";

    @Test void everyListedTypeIsInThePinnedJar() {
        for (String name : INTERNAL_TYPES) {
            assertDoesNotThrow(() -> Class.forName("com.openui.lang." + name, false, getClass().getClassLoader()),
                    () -> "openui-lang no longer has " + name + ": read the new sources and update this list");
        }
    }

    @Test void onlyTheBoundaryUsesModuleInternalDeclarations() throws IOException {
        Path root = Path.of("..").toAbsolutePath().normalize();
        assertTrue(Files.isDirectory(root.resolve("openui-fx/src/main/java")), root::toString);
        var offenders = new TreeMap<String, Set<String>>();
        var found = new HashSet<String>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                String relative = root.relativize(file).toString().replace('\\', '/');
                if (!relative.contains("/src/main/") || relative.contains("/build/")) continue;
                String name = file.getFileName().toString();
                if (BOUNDARY.contains(name) && relative.startsWith("openui-fx/src/main/java/dev/openuifx/adapter/")) {
                    found.add(name);
                    continue;
                }
                var uses = uses(file);
                if (!uses.isEmpty()) offenders.put(relative, uses);
            }
        }
        assertEquals(BOUNDARY, found, "the boundary classes moved");
        assertEquals(Map.of(), offenders, "Route these through LangInternals or LangSyntax");
    }

    /**
     * {@code PendingSlots} and {@code UnknownSlots} match a slot to a call's argument by position,
     * without the prop mapping lowering adds, because the calls they read come straight from
     * {@code Parser.parseStatement}, which builds every {@code AstNode.Comp} with no mapping. This
     * holds for every prefix of the demos and conformance inputs, as a stream shows them.
     */
    @Test void parsedStatementsCarryNoPropMapping() throws IOException {
        Path demos = Path.of("../examples/src/main/resources/dev/openuifx/examples/demos");
        var sources = new ArrayList<String>();
        try (var files = Files.list(demos)) {
            for (Path file : files.sorted().toList()) sources.add(Files.readString(file));
        }
        try (var folders = Fixtures.folders()) {
            folders.filter(dir -> Files.exists(dir.resolve("input.oui")) || Files.exists(dir.resolve("chunks.json")))
                    .forEach(dir -> sources.add(Fixtures.source(dir)));
        }
        int calls = 0;
        for (String source : sources) {
            for (int end = 1; end <= source.length(); end++) {
                for (var row : LangSyntax.statements(source.substring(0, end)).rows()) {
                    AstNode expression = row.id() == null ? null : row.expression();
                    if (expression == null) continue;
                    var found = new ArrayList<AstNode.Comp>();
                    LangSyntax.walk(expression, node -> { if (node instanceof AstNode.Comp call) found.add(call); });
                    for (AstNode.Comp call : found) {
                        calls++;
                        assertNull(call.getMappedKeys$com_openui_openui_lang(), () -> call.getName() + " in " + row.id());
                        assertNull(call.getMappedValues$com_openui_openui_lang(), () -> call.getName() + " in " + row.id());
                    }
                }
            }
        }
        assertTrue(calls > 10_000, "only " + calls + " calls checked");
    }

    @Test void theScannerFindsEachKindOfUse() throws IOException {
        Path probe = Files.createTempFile("Probe", ".java");
        try {
            Files.writeString(probe, """
                    import com.openui.lang.*;
                    import static com.openui.lang.TokenKind.*;
                    class Probe {
                        // Lexer in a comment, and "Parser.INSTANCE" in a string, do not count.
                        void a(AstNode.Comp call, ParseResult result) {
                            String s = "Lexer";
                            var p = new OpenUIArray(values, false);
                            var q = new OpenUIArray(List.of());
                            var e = new ParseResult(library, () -> null);
                            Object id = call.cid;
                            Object m = result.getProgram$com_openui_openui_lang();
                            boolean f = DepthKt.fits(1, 2);
                            Statements.INSTANCE.split(null);
                        }
                    }
                    """);
            assertEquals(Set.of("TokenKind", "new OpenUIArray(2 arguments)", "new ParseResult", ".cid",
                    "internal member", "DepthKt.fits", "Statements"), uses(probe));
        } finally {
            Files.delete(probe);
        }
    }

    /** What a source file uses of openui-lang's internal declarations. */
    static Set<String> uses(Path file) {
        String source;
        try { source = Files.readString(file); }
        catch (IOException e) { throw new UncheckedIOException(e); }
        var uses = new TreeSet<String>();
        if (source.contains(SUFFIX)) uses.add("internal member");
        String code = code(source);
        boolean wildcard = Pattern.compile("import\\s+com\\.openui\\.lang\\.\\*\\s*;").matcher(code).find();
        boolean lang = wildcard || code.contains("com.openui.lang.");
        if (!lang) return uses;
        var shadowed = shadowed(file, code);
        for (String type : INTERNAL_TYPES) {
            if (Pattern.compile("com\\.openui\\.lang\\." + type + "\\b").matcher(code).find()) uses.add(type);
            else if (wildcard && !shadowed.contains(type)
                    && Pattern.compile("(?<![\\w$.])" + type + "\\b").matcher(code).find()) uses.add(type);
        }
        for (String type : INTERNAL_CONSTRUCTORS)
            if (Pattern.compile("\\bnew\\s+(com\\.openui\\.lang\\.)?" + type + "\\s*\\(").matcher(code).find()
                    && !shadowed.contains(type)) uses.add("new " + type);
        if (Pattern.compile("\\bnew\\s+(com\\.openui\\.lang\\.)?(AstNode|OpenUIValue)\\s*\\.\\s*(\\w+)\\s*\\(").matcher(code)
                .results().anyMatch(m -> m.group(2).equals("AstNode") || m.group(3).equals("Null")))
            uses.add("new AstNode or OpenUIValue.Null");
        // OpenUIArray(List) and OpenUIObject(List) are public; the array forms are internal.
        arguments(code, "OpenUIArray", 2, uses);
        arguments(code, "OpenUIObject", 2, uses);
        var field = INTERNAL_FIELD.matcher(code);
        while (field.find()) uses.add("." + field.group(1));
        var facade = INTERNAL_FACADE.matcher(code);
        while (facade.find()) uses.add(facade.group().replaceAll("\\s", ""));
        return uses;
    }

    /** Records {@code new type(...)} calls with at least {@code internal} top-level arguments. */
    private static void arguments(String code, String type, int internal, Set<String> uses) {
        Matcher call = Pattern.compile("\\bnew\\s+(com\\.openui\\.lang\\.)?" + type + "\\s*\\(").matcher(code);
        while (call.find()) {
            int depth = 1, count = 1;
            for (int i = call.end(); i < code.length() && depth > 0; i++) {
                char c = code.charAt(i);
                if (c == '(' || c == '[' || c == '{') depth++;
                else if (c == ')' || c == ']' || c == '}') depth--;
                else if (c == ',' && depth == 1) count++;
            }
            if (count >= internal) uses.add("new " + type + "(" + count + " arguments)");
        }
    }

    /** Names the file or its package declares, which a simple name then means instead. */
    private static Set<String> shadowed(Path file, String code) {
        var names = new HashSet<String>();
        var declared = Pattern.compile("\\b(class|record|enum|interface)\\s+(\\w+)").matcher(code);
        while (declared.find()) names.add(declared.group(2));
        try (Stream<Path> siblings = Files.list(file.getParent())) {
            siblings.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".java"))
                    .forEach(n -> names.add(n.substring(0, n.length() - 5)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return names;
    }

    /** The source with comments removed and string, text block and character literals emptied. */
    static String code(String source) {
        var out = new StringBuilder(source.length());
        int i = 0, n = source.length();
        while (i < n) {
            char c = source.charAt(i);
            if (source.startsWith("//", i)) {
                while (i < n && source.charAt(i) != '\n') i++;
            } else if (source.startsWith("/*", i)) {
                int end = source.indexOf("*/", i + 2);
                i = end < 0 ? n : end + 2;
                out.append(' ');
            } else if (source.startsWith("\"\"\"", i)) {
                int end = i + 3;
                while (end < n && !source.startsWith("\"\"\"", end)) end += source.charAt(end) == '\\' ? 2 : 1;
                i = Math.min(n, end + 3);
                out.append("\"\"");
            } else if (c == '"' || c == '\'') {
                int end = i + 1;
                while (end < n && source.charAt(end) != c && source.charAt(end) != '\n')
                    end += source.charAt(end) == '\\' ? 2 : 1;
                i = Math.min(n, end + 1);
                out.append(c).append(c);
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }
}
