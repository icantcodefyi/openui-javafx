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
 * that file in the repository, so the code a reader copies is the code the build compiles
 * and tests.
 */
class DocSnippetsTest {
    private static final Pattern SNIPPET = Pattern.compile(
            "<!-- file: (\\S+) -->\\n```[a-z]*\\n(.*?)\\n```", Pattern.DOTALL);
    /** Guides and the least number of files each one must show. */
    private static final Map<String, Integer> GUIDES = Map.of(
            "docs/getting-started.md", 5,
            "docs/custom-components.md", 3);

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
                Path file = root.resolve(matcher.group(1));
                if (!Files.isRegularFile(file)) {
                    problems.add(guide.getKey() + " shows " + matcher.group(1) + ", which does not exist");
                    continue;
                }
                String expected = Files.readString(file).replace("\r\n", "\n").stripTrailing();
                if (!expected.equals(matcher.group(2).stripTrailing())) {
                    problems.add(guide.getKey() + " differs from " + matcher.group(1)
                            + ". Copy the file into the guide, or the guide into the file.");
                }
            }
            if (found < guide.getValue()) {
                problems.add(guide.getKey() + " shows " + found + " files, expected at least " + guide.getValue());
            }
        }
        assertTrue(problems.isEmpty(), () -> String.join("\n", problems));
    }
}
