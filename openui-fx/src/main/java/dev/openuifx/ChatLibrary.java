package dev.openuifx;

import com.openui.lang.Library;
import dev.openuifx.adapter.Program;

/**
 * The chat catalog: 84 components for chat replies, each with a {@code Card} root.
 * Render it with {@code ChatComponents.createRegistry()} from {@code openui-fx-components}.
 *
 * <pre>{@code
 * OpenUIView chat = new OpenUIView(ChatLibrary.load(), ChatComponents.createRegistry());
 * String systemPrompt = ChatLibrary.prompt();
 * }</pre>
 */
public final class ChatLibrary {
    private ChatLibrary() {}

    private static class Catalog {
        static final String JSON = StandardLibrary.resource("chat.json");
        static final Library LIBRARY = Program.library(JSON);
    }

    /**
     * Returns the parsed library, shared and immutable.
     *
     * @return the chat library
     */
    public static Library load() { return Catalog.LIBRARY; }

    /**
     * Returns the library as JSON, for {@code LibrarySpec.fromJson}.
     *
     * @return the spec JSON
     */
    public static String spec() { return Catalog.JSON; }

    /**
     * Returns the upstream chat system prompt.
     *
     * @return the prompt text
     */
    public static String prompt() { return StandardLibrary.resource("chat-prompt.txt"); }
}
