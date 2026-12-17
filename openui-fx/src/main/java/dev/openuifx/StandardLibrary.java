package dev.openuifx;

import com.openui.lang.Library;
import dev.openuifx.adapter.Program;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * The standard catalog of 82 components, shared by the system prompt and the parser.
 * Render it with {@code StandardComponents.createRegistry()} from {@code openui-fx-components}.
 *
 * <pre>{@code
 * OpenUIView view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
 * String systemPrompt = StandardLibrary.prompt();
 * }</pre>
 */
public final class StandardLibrary {
    private StandardLibrary() {}

    private static class Catalog {
        static final String JSON = resource("standard.json");
        static final Library LIBRARY = Program.library(JSON);
    }

    /**
     * Returns the parsed library, shared and immutable.
     *
     * @return the standard library
     */
    public static Library load() { return Catalog.LIBRARY; }

    /**
     * Returns the library as JSON. Extend it with {@code LibrarySpec.fromJson(spec()).extend()}.
     *
     * @return the spec JSON
     */
    public static String spec() { return Catalog.JSON; }

    /**
     * Returns the system prompt that teaches a model this library.
     *
     * @return the prompt text
     */
    public static String prompt() { return resource("prompt.txt"); }

    static String resource(String name) {
        try (var input = Objects.requireNonNull(StandardLibrary.class.getResourceAsStream(name), name)) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
