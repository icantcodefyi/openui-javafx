package dev.openuifx.examples;

import dev.openuifx.OpenUIValues;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The JBang demos resolve published artifacts. Keep the scripts, their resources and the catalog
 * in step with the examples and the documented releases.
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
        var catalog = (Map<?, ?>) OpenUIValues.toJava(OpenUIValues.fromJson(read("jbang-catalog.json")));
        var aliases = (Map<?, ?>) catalog.get("aliases");
        for (var script : Map.of("openui", "jbang/OpenUIDemo.java", "answers", "jbang/Answers.java").entrySet()) {
            assertTrue(Files.isRegularFile(ROOT.resolve(script.getValue())));
            var demo = assertInstanceOf(Map.class, aliases.get(script.getKey()));
            var smoke = assertInstanceOf(Map.class, aliases.get(script.getKey() + "-smoke"));
            assertEquals(script.getValue(), demo.get("script-ref"));
            assertEquals(script.getValue(), smoke.get("script-ref"));
            assertEquals(List.of("--smoke"), smoke.get("arguments"));
            var properties = assertInstanceOf(Map.class, smoke.get("properties"));
            assertEquals("Monocle", properties.get("glass.platform"));
            assertEquals("Headless", properties.get("monocle.platform"));
        }
    }

    @Test
    void answerDeskIncludesItsSourcesAndResources() throws IOException {
        String script = read("jbang/Answers.java");
        for (String module : List.of("openui-fx-components", "openui-fx-monid")) {
            Pattern artifact = Pattern.compile("io.github.icantcodefyi:" + module + ":([0-9.]+)");
            assertEquals(first(artifact, read("docs/monid.md")), first(artifact, script));
        }
        Path main = ROOT.resolve("examples-monid/src/main");
        for (String folder : List.of("java", "resources")) {
            Path base = main.resolve(folder);
            try (var files = Files.walk(base)) {
                for (Path file : files.filter(Files::isRegularFile).toList()) {
                    String name = base.relativize(file).toString().replace('\\', '/');
                    if (!name.endsWith(".java") && !name.endsWith(".css") && !name.endsWith(".json")) continue;
                    String directive = folder.equals("java") ? "//SOURCES " : "//FILES " + name + "=";
                    assertTrue(script.contains(directive + "../examples-monid/src/main/" + folder + "/" + name), name);
                }
            }
        }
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
