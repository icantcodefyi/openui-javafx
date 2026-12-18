package dev.openuifx.examples;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Keeps the guides honest. A code block that follows {@code <!-- file: path -->} must equal
 * that file in the repository, and one that follows {@code <!-- excerpt: path -->} must equal
 * consecutive lines of it, apart from their common indentation. So the code a reader copies is
 * the code the build compiles and tests.
 */
class DocSnippetsTest {
    private static final Pattern SNIPPET = Pattern.compile(
            "<!-- (file|excerpt): (\\S+) -->\\n```[a-z]*\\n(.*?)\\n```", Pattern.DOTALL);
    /** Pages and the least number of snippets each one must show. */
    private static final Map<String, Integer> GUIDES = Map.of(
            "docs/getting-started.md", 5,
            "docs/custom-components.md", 3,
            "README.md", 2,
            "examples-desk/README.md", 3,
            "examples-swing/README.md", 4);

    @Test
    void guidesShowTheFilesTheBuildTests() throws IOException {
        Path root = Path.of(System.getProperty("repoRoot", ".."));
        List<String> problems = new ArrayList<>();
        for (var guide : GUIDES.entrySet()) {
            String text = Files.readString(root.resolve(guide.getKey())).replace("\r\n", "\n");
            var matcher = SNIPPET.matcher(text);
            int found = 0;
            while (matcher.find()) {
                found++;
                String kind = matcher.group(1);
                String path = matcher.group(2);
                String shown = matcher.group(3).stripTrailing();
                Path file = root.resolve(path);
                if (!Files.isRegularFile(file)) {
                    problems.add(guide.getKey() + " shows " + path + ", which does not exist");
                    continue;
                }
                String expected = Files.readString(file).replace("\r\n", "\n").stripTrailing();
                boolean matches = kind.equals("file") ? expected.equals(shown) : containsLines(expected, shown);
                if (!matches) {
                    problems.add(guide.getKey() + " differs from " + path
                            + ". Copy the file into the guide, or the guide into the file.");
                }
            }
            if (found < guide.getValue()) {
                problems.add(guide.getKey() + " shows " + found + " snippets, expected at least " + guide.getValue());
            }
        }
        assertTrue(problems.isEmpty(), () -> String.join("\n", problems));
    }

    private static boolean containsLines(String file, String excerpt) {
        List<String> wanted = dedent(excerpt.lines().toList());
        List<String> lines = file.lines().toList();
        for (int i = 0; i + wanted.size() <= lines.size(); i++) {
            if (dedent(lines.subList(i, i + wanted.size())).equals(wanted)) return true;
        }
        return false;
    }

    private static List<String> dedent(List<String> lines) {
        int indent = lines.stream().filter(line -> !line.isBlank())
                .mapToInt(line -> line.length() - line.stripLeading().length()).min().orElse(0);
        return lines.stream().map(line -> line.isBlank() ? "" : line.substring(indent)).toList();
    }
}
