package dev.openuifx;

import com.openui.lang.Library;
import dev.openuifx.adapter.Program;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/** The immutable 82-component React UI catalog. JavaFX renderers are registered separately. */
public final class StandardLibrary {
    private StandardLibrary() {}

    private static class Catalog {
        static final String JSON = resource("standard.json");
        static final Library LIBRARY = Program.library(JSON);
    }

    public static Library load() { return Catalog.LIBRARY; }
    public static String spec() { return Catalog.JSON; }
    public static String prompt() { return resource("prompt.txt"); }

    private static String resource(String name) {
        try (var input = Objects.requireNonNull(StandardLibrary.class.getResourceAsStream(name), name)) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
