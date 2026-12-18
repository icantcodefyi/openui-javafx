package dev.openuifx.examples;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The JBang demo resolves the published artifact, so nothing compiles it here. These checks keep
 * it in step with the repository: the same flight booking program, the release the README names
 * and the JavaFX version the build uses.
 */
class JBangDemoTest {
    private static final Path ROOT = Path.of(System.getProperty("repoRoot", ".."));

    @Test
    void embedsTheFlightBookingDemo() throws IOException {
        String script = read("jbang/OpenUIDemo.java");
        Matcher block = Pattern.compile("String PROGRAM = \"\"\"\\n(.*?)\"\"\";", Pattern.DOTALL).matcher(script);
        assertTrue(block.find(), "OpenUIDemo.java has no PROGRAM text block");
        String demo = read("examples/src/main/resources/dev/openuifx/examples/demos/02-flight-booking.openui");
        assertEquals(demo, block.group(1).stripIndent(),
                "Copy 02-flight-booking.openui into OpenUIDemo.PROGRAM");
    }

    @Test
    void usesTheReleaseTheReadmeNames() throws IOException {
        Pattern artifact = Pattern.compile("io.github.icantcodefyi:openui-fx-components:([0-9.]+)");
        assertEquals(first(artifact, read("README.md")), first(artifact, read("jbang/OpenUIDemo.java")));
    }

    @Test
    void usesTheBuildsJavaFx() throws IOException {
        String version = first(Pattern.compile("javafx \\{ version = \"([0-9.]+)\""), read("examples/build.gradle.kts"));
        String script = read("jbang/OpenUIDemo.java");
        for (String module : new String[] {"base", "graphics", "controls"}) {
            assertTrue(script.contains("//DEPS org.openjfx:javafx-" + module + ":" + version + ":${os.detected.jfxname}"),
                    "OpenUIDemo.java should depend on javafx-" + module + " " + version);
        }
    }

    @Test
    void catalogAliasesRunTheScript() throws IOException {
        String catalog = read("jbang-catalog.json");
        Matcher refs = Pattern.compile("\"script-ref\": \"([^\"]+)\"").matcher(catalog);
        int count = 0;
        while (refs.find()) {
            count++;
            assertTrue(Files.isRegularFile(ROOT.resolve(refs.group(1))), refs.group(1) + " does not exist");
        }
        assertEquals(2, count, "Expected the openui and openui-smoke aliases");
    }

    private static String read(String path) throws IOException {
        return Files.readString(ROOT.resolve(path)).replace("\r\n", "\n");
    }

    private static String first(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        assertTrue(matcher.find(), "No match for " + pattern);
        return matcher.group(1);
    }
}
