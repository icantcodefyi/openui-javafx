package dev.openuifx.adapter;

import com.openui.lang.Library;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link LangInternals} fails with one message naming the required and found openui-lang versions
 * when the class path holds an openui-lang without the internals it reads.
 */
class LangInternalsGuardTest {
    private static final ClassLoader LOADER = LangInternals.class.getClassLoader();

    @Test void thePinnedJarHasEveryMember() {
        assertNull(LangInternals.incompatibility(LangInternals.MEMBERS, LOADER));
        assertTrue(LangInternals.foundVersion(LOADER).startsWith("openui-lang " + LangInternals.REQUIRED_VERSION),
                LangInternals.foundVersion(LOADER));
    }

    /**
     * The list the guard checks is exactly the module-internal members the compiled adapter uses,
     * read from the constant pools of every main class, so a member added to {@link LangSyntax} or
     * {@link LanguageRules} without a line in {@link LangInternals#MEMBERS} fails here, as does a
     * stale line. Only the three boundary classes and their nested classes may use one.
     */
    @Test void theListIsEveryInternalMemberTheAdapterUses() throws Exception {
        Path classes = Path.of(LangInternals.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        var used = new TreeMap<String, Set<String>>();
        try (var files = Files.walk(classes)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".class")).toList()) {
                String user = classes.relativize(file).toString().replace('\\', '/');
                for (String member : internalReferences(Files.readAllBytes(file)))
                    used.computeIfAbsent(member, k -> new TreeSet<>()).add(user);
            }
        }
        var users = new TreeSet<String>();
        used.values().forEach(users::addAll);
        for (String user : users) {
            String name = user.substring(user.lastIndexOf('/') + 1).replaceAll("[$.].*", "");
            assertTrue(Set.of("LangInternals", "LangSyntax", "LanguageRules").contains(name), user + " uses an internal member");
        }
        var listed = new TreeSet<String>();
        for (var member : LangInternals.MEMBERS) listed.add(key(member));
        assertEquals(listed.size(), LangInternals.MEMBERS.size(), "a member is listed twice");
        var missing = new TreeSet<>(used.keySet());
        missing.removeAll(listed);
        var stale = new TreeSet<>(listed);
        stale.removeAll(used.keySet());
        assertEquals(Set.of(), missing, "used but not checked");
        assertEquals(Set.of(), stale, "checked but no longer used");
        assertTrue(listed.size() > 50, listed::toString);
    }

    private static String key(LangInternals.Member member) {
        return member.owner() + "." + member.name()
                + (member.parameters() == null ? "" : "(" + String.join(", ", member.parameters()) + ")");
    }

    /**
     * The fields, methods and constructors of openui-lang a class file refers to that are module-internal,
     * by {@link LangInternalsBoundaryTest}'s rules, as {@link #key} writes them.
     */
    static Set<String> internalReferences(byte[] classFile) throws IOException {
        var in = new DataInputStream(new ByteArrayInputStream(classFile));
        in.skipBytes(8);
        int count = in.readUnsignedShort();
        var utf = new String[count];
        var refs = new ArrayList<int[]>();
        var pairs = new int[count][];
        var classes = new int[count];
        for (int i = 1; i < count; i++) {
            int tag = in.readUnsignedByte();
            switch (tag) {
                case 1 -> utf[i] = in.readUTF();
                case 7 -> classes[i] = in.readUnsignedShort();
                case 9, 10, 11 -> refs.add(new int[] {tag, in.readUnsignedShort(), in.readUnsignedShort()});
                case 12 -> pairs[i] = new int[] {in.readUnsignedShort(), in.readUnsignedShort()};
                case 8, 16, 19, 20 -> in.skipBytes(2);
                case 15 -> in.skipBytes(3);
                case 3, 4, 17, 18 -> in.skipBytes(4);
                case 5, 6 -> { in.skipBytes(8); i++; }
                default -> throw new IOException("constant pool tag " + tag);
            }
        }
        var out = new TreeSet<String>();
        for (int[] ref : refs) {
            String owner = utf[classes[ref[1]]];
            if (!owner.startsWith("com/openui/lang/")) continue;
            String type = owner.substring("com/openui/lang/".length());
            String name = utf[pairs[ref[2]][0]], descriptor = utf[pairs[ref[2]][1]];
            boolean field = ref[0] == 9;
            var parameters = field ? null : parameters(descriptor);
            if (!internal(type, name, field, parameters)) continue;
            out.add(owner.replace('/', '.') + "." + name + (field ? "" : "(" + String.join(", ", parameters) + ")"));
        }
        return out;
    }

    private static boolean internal(String type, String name, boolean field, List<String> parameters) {
        String top = type.replaceAll("\\$.*", "");
        if (LangInternalsBoundaryTest.INTERNAL_TYPES.contains(top) || name.endsWith("$com_openui_openui_lang")) return true;
        if (top.equals("DepthKt") || type.equals("OpenUIValueKt") && Set.of("holdsAstData", "getPv").contains(name)) return true;
        if (field) return Set.of("cid", "lowered").contains(name);
        if (!name.equals("<init>")) return false;
        return LangInternalsBoundaryTest.INTERNAL_CONSTRUCTORS.contains(type) || top.equals("AstNode") && !type.equals("AstNode")
                || type.equals("OpenUIValue$Null")
                || (type.equals("OpenUIArray") || type.equals("OpenUIObject")) && parameters.stream().anyMatch(p -> p.endsWith("[]"));
    }

    /** A method descriptor's parameter types, as Java names with {@code []} for arrays. */
    private static List<String> parameters(String descriptor) {
        var out = new ArrayList<String>();
        int i = 1;
        while (descriptor.charAt(i) != ')') {
            int dims = 0;
            while (descriptor.charAt(i) == '[') { dims++; i++; }
            String name;
            if (descriptor.charAt(i) == 'L') {
                int end = descriptor.indexOf(';', i);
                name = descriptor.substring(i + 1, end).replace('/', '.');
                i = end + 1;
            } else {
                name = switch (descriptor.charAt(i++)) {
                    case 'Z' -> "boolean"; case 'I' -> "int"; case 'J' -> "long"; case 'D' -> "double";
                    case 'F' -> "float"; case 'C' -> "char"; case 'B' -> "byte"; default -> "short";
                };
            }
            out.add(name + "[]".repeat(dims));
        }
        return out;
    }

    @Test void aMissingMemberIsNamedWithBothVersions() {
        var members = new ArrayList<>(LangInternals.MEMBERS);
        members.add(new LangInternals.Member("com.openui.lang.Library", "getSchemaV2$com_openui_openui_lang"));
        String message = LangInternals.incompatibility(members, LOADER);
        assertNotNull(message);
        assertTrue(message.startsWith("OpenUI/FX needs com.openui:openui-lang 1.3.0, but the class path has openui-lang 1.3.0 ("),
                message);
        assertTrue(message.contains("lacks: com.openui.lang.Library.getSchemaV2$com_openui_openui_lang()."), message);
    }

    /**
     * A jar named as a later release that lacks {@code AstData}: the first call into the class
     * throws the guard's {@link IllegalStateException}, not a {@link NoClassDefFoundError} from
     * the call site, and every later call throws the same message.
     */
    @Test void anotherVersionFailsAtFirstUse(@TempDir Path dir) throws Exception {
        String first = firstUse(dir, "AstData", LangInternals.class, "preprocess");
        assertTrue(first.contains("lacks: com.openui.lang.AstData.INSTANCE, com.openui.lang.AstData.toData(AstNode)."), first);
    }

    /**
     * The same holds when the missing class is one only {@link LangSyntax} and {@link LanguageRules}
     * use, such as the lexer: the guard covers their members too and runs before their first call.
     */
    @Test void aMissingLexerFailsInLangSyntaxToo(@TempDir Path dir) throws Exception {
        String first = firstUse(dir, "Lexer", LangSyntax.class, "tokenize");
        assertTrue(first.contains("lacks: com.openui.lang.Lexer.INSTANCE, com.openui.lang.Lexer.tokenize(CharSequence)."), first);
    }

    /**
     * Calls {@code type.method("root = Stack([])")} twice against a copy of the openui-lang jar named
     * as a later release, without {@code missing}, and returns the message both calls fail with.
     */
    private static String firstUse(Path dir, String missing, Class<?> type, String method) throws Exception {
        Path real = jarOf(Library.class);
        Path changed = dir.resolve("openui-lang-1.4.0.jar");
        try (var in = new ZipFile(real.toFile()); var out = new ZipOutputStream(Files.newOutputStream(changed))) {
            for (var entries = in.entries(); entries.hasMoreElements(); ) {
                ZipEntry entry = entries.nextElement();
                if (entry.getName().equals("com/openui/lang/" + missing + ".class")) continue;
                out.putNextEntry(new ZipEntry(entry.getName()));
                try (InputStream bytes = in.getInputStream(entry)) { bytes.transferTo(out); }
                out.closeEntry();
            }
        }
        URL[] path = {jarOf(LangInternals.class).toUri().toURL(), changed.toUri().toURL(),
                jarOf(kotlin.jvm.functions.Function0.class).toUri().toURL()};
        try (var loader = new URLClassLoader(path, ClassLoader.getPlatformClassLoader())) {
            var call = Class.forName(type.getName(), true, loader).getDeclaredMethod(method, String.class);
            call.setAccessible(true);
            String first = null;
            for (int i = 0; i < 2; i++) {
                var thrown = assertThrows(InvocationTargetException.class, () -> call.invoke(null, "root = Stack([])"));
                var cause = assertInstanceOf(IllegalStateException.class, thrown.getCause());
                if (first == null) first = cause.getMessage();
                else assertEquals(first, cause.getMessage());
            }
            assertTrue(first.startsWith("OpenUI/FX needs com.openui:openui-lang 1.3.0, but the class path has openui-lang 1.4.0 ("),
                    first);
            assertTrue(first.contains("openui-lang-1.4.0.jar"), first);
            assertTrue(first.contains("Pin com.openui:openui-lang:1.3.0"), first);
            return first;
        }
    }

    private static Path jarOf(Class<?> type) throws URISyntaxException {
        return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI());
    }
}
