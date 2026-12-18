package dev.openuifx.adapter;

import com.openui.lang.*;

import java.io.*;
import java.net.URISyntaxException;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

final class Fixtures {
    static final Path ROOT = root();
    static final Library LIBRARY = Catalog.forRenderer(Library.Companion.fromJson(text(ROOT, "library.json"), Map.of("Upper",
            args -> Values.of(args.get("text").toJsString().toUpperCase(Locale.ROOT)))));

    private static Path root() {
        try { return Paths.get(Objects.requireNonNull(Fixtures.class.getResource("/conformance")).toURI()); }
        catch (URISyntaxException e) { throw new IllegalStateException(e); }
    }

    static Stream<Path> folders() throws IOException {
        try (var paths = Files.walk(ROOT, 2)) {
            return paths.filter(Files::isDirectory).filter(p -> p.getParent().getParent().equals(ROOT))
                    .sorted().toList().stream();
        }
    }

    /**
     * What a view streaming {@code source} one character at a time shows after each character, as
     * the text a one-shot render must be given to show the same: the longest prefix of source whose
     * parser text the view parses, without a tail TailScanner holds back, or, when slots wait on a
     * statement still arriving (HeldValues), the parser's text with those slots held. The held text
     * comes from HeldValues itself, so the prefix tests check that the view shows what that text
     * renders to, not the rule. SettledBranchesTest checks the rule against written frames.
     */
    static String[] shownTexts(String source, Library library) {
        var scanner = new TailScanner(library);
        var parsed = new ParserText(scanner);
        var held = new HeldValues(library);
        var texts = new String[source.length() + 1];
        texts[0] = "";
        int shown = 0;
        for (int i = 1; i <= source.length(); i++) {
            int moved = parsed.append(java.nio.CharBuffer.wrap(source, 0, i), shown);
            if (moved >= 0) {
                shown = moved;
                held.reset();
            }
            shown = Program.nextShown(scanner, shown, Program.end(scanner, parsed.source(), library), parsed.length());
            var holds = held.apply(parsed.source(), shown, scanner);
            texts[i] = holds != null ? holds.text() : source.substring(0, parsed.textOffset(shown));
        }
        return texts;
    }

    static String text(Path dir, String file) {
        try { return Files.readString(dir.resolve(file)); }
        catch (IOException ex) { throw new UncheckedIOException(ex); }
    }

    static Object json(Path dir, String file) {
        return Values.unwrap(OpenUIValue.Companion.fromJson(text(dir, file)));
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> dict(Object value) { return (Map<String, Object>) value; }
    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> rows(Object list) { return (List<Map<String, Object>>) list; }

    static String source(Path dir) {
        if (Files.exists(dir.resolve("chunks.json"))) return String.join("", chunks(dir));
        return text(dir, "input.oui");
    }

    @SuppressWarnings("unchecked")
    static List<String> chunks(Path dir) { return (List<String>) json(dir, "chunks.json"); }

    static boolean matches(Map<String, Object> wanted, Map<String, Object> actual) {
        return wanted.entrySet().stream().allMatch(e -> Objects.equals(e.getValue(), actual.get(e.getKey())));
    }

    static void checkKeys(Map<String, Object> wanted, Map<String, Object> actual) {
        wanted.forEach((k, v) -> assertEquals(v, actual.get(k), k));
    }
}
