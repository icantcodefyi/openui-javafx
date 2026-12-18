package dev.openuifx.adapter;

import com.openui.lang.Library;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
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

    /** Every mangled internal method the class calls is in the list it checks. */
    @Test void theListCoversEveryInternalMethodCalled() throws IOException {
        String source = Files.readString(Path.of("src/main/java/dev/openuifx/adapter/LangInternals.java"));
        // Calls only, not the names the list itself builds from SUFFIX.
        var called = new TreeSet<String>();
        var m = Pattern.compile("\\.(\\w+)\\$com_openui_openui_lang\\(\\)").matcher(source);
        while (m.find()) called.add(m.group(1) + "$com_openui_openui_lang");
        Set<String> listed = LangInternals.MEMBERS.stream().map(LangInternals.Member::name).collect(Collectors.toSet());
        assertFalse(called.isEmpty());
        for (String name : called) assertTrue(listed.contains(name), name + " is called but not checked");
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
        Path real = jarOf(Library.class);
        Path changed = dir.resolve("openui-lang-1.4.0.jar");
        try (var in = new ZipFile(real.toFile()); var out = new ZipOutputStream(Files.newOutputStream(changed))) {
            for (var entries = in.entries(); entries.hasMoreElements(); ) {
                ZipEntry entry = entries.nextElement();
                if (entry.getName().equals("com/openui/lang/AstData.class")) continue;
                out.putNextEntry(new ZipEntry(entry.getName()));
                try (InputStream bytes = in.getInputStream(entry)) { bytes.transferTo(out); }
                out.closeEntry();
            }
        }
        URL[] path = {jarOf(LangInternals.class).toUri().toURL(), changed.toUri().toURL(),
                jarOf(kotlin.jvm.functions.Function0.class).toUri().toURL()};
        try (var loader = new URLClassLoader(path, ClassLoader.getPlatformClassLoader())) {
            Class<?> internals = Class.forName(LangInternals.class.getName(), true, loader);
            var preprocess = internals.getDeclaredMethod("preprocess", String.class);
            preprocess.setAccessible(true);
            String first = null;
            for (int i = 0; i < 2; i++) {
                var thrown = assertThrows(InvocationTargetException.class, () -> preprocess.invoke(null, "root = Stack([])"));
                var cause = assertInstanceOf(IllegalStateException.class, thrown.getCause());
                if (first == null) first = cause.getMessage();
                else assertEquals(first, cause.getMessage());
            }
            assertTrue(first.startsWith("OpenUI/FX needs com.openui:openui-lang 1.3.0, but the class path has openui-lang 1.4.0 ("),
                    first);
            assertTrue(first.contains("openui-lang-1.4.0.jar"), first);
            assertTrue(first.contains("lacks: com.openui.lang.AstData.INSTANCE, com.openui.lang.AstData.toData(AstNode)."), first);
            assertTrue(first.contains("Pin com.openui:openui-lang:1.3.0"), first);
        }
    }

    private static Path jarOf(Class<?> type) throws URISyntaxException {
        return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI());
    }
}
