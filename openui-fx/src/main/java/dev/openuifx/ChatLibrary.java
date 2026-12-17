package dev.openuifx;

import com.openui.lang.Library;
import dev.openuifx.adapter.Program;

/** Upstream chat catalog. Use with ChatComponents.createRegistry() and a Card root. */
public final class ChatLibrary {
    private ChatLibrary() {}

    private static class Catalog {
        static final String JSON = StandardLibrary.resource("chat.json");
        static final Library LIBRARY = Program.library(JSON);
    }

    public static Library load() { return Catalog.LIBRARY; }
    public static String spec() { return Catalog.JSON; }
    public static String prompt() { return StandardLibrary.resource("chat-prompt.txt"); }
}
