package dev.openuifx.adapter;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** openui-lang's module-internal members are read through {@link LangInternals} and nowhere else. */
class LangInternalsBoundaryTest {
    // Split so this file does not match itself.
    private static final String SUFFIX = "$com_openui_" + "openui_lang";

    @Test void onlyLangInternalsUsesKotlinInternalMembers() throws IOException {
        Path root = Path.of("..").toAbsolutePath().normalize();
        assertTrue(Files.isDirectory(root.resolve("openui-fx/src/main/java")), root::toString);
        List<String> offenders;
        try (Stream<Path> files = Files.walk(root)) {
            offenders = files.filter(f -> f.toString().endsWith(".java") || f.toString().endsWith(".kt"))
                    .filter(f -> root.relativize(f).toString().replace('\\', '/').contains("/src/"))
                    .filter(f -> !f.getFileName().toString().equals("LangInternals.java"))
                    .filter(f -> {
                        try { return Files.readString(f).contains(SUFFIX); }
                        catch (IOException e) { throw new java.io.UncheckedIOException(e); }
                    })
                    .map(f -> root.relativize(f).toString()).sorted().toList();
        }
        assertEquals(List.of(), offenders, "Route these through dev.openuifx.adapter.LangInternals");
    }
}
