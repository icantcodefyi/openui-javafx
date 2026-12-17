package dev.openuifx.examples;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class FencesTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "```openui\nroot = Stack([a])\na = TextContent(\"hi\")\n```",
            "  \n```openui\r\nroot = Stack([a])\r\n```\r\n\n",
            "```\nroot = Stack([])\n```\n",
            "```openui-lang\nroot = Stack([])```",
            "root = Stack([])\n```",
            "root = Stack([a])\na = MarkDownRenderer(\"```\n code \n```\")\n",
            "```openui\nroot = Stack([])\n```\nHope this helps",
            "``` root = Stack([])\n",
            "`x",
            "```openui\nroot = Stack([])\n``",
            "```openui",
            "```openui\n```",
            ""
    })
    void everySplitOnlyEverAppends(String raw) {
        String whole = Fences.clean(raw, true);
        for (int size = 1; size <= raw.length(); size++) {
            var shown = new StringBuilder();
            for (int end = size; end < raw.length() + size; end += size) {
                String next = Fences.clean(raw.substring(0, Math.min(end, raw.length())), false);
                assertTrue(next.startsWith(shown.toString()), "Rewrote sent text at chunk size " + size);
                shown.append(next.substring(shown.length()));
            }
            assertTrue(whole.startsWith(shown.toString()), "Finish rewrote sent text at chunk size " + size);
        }
    }

    @Test
    void stripsOnlyTheWrappingFences() {
        assertEquals("root = Stack([])", Fences.clean("```openui\nroot = Stack([])\n```\n", true));
        assertEquals("root = Stack([])", Fences.clean("```openui\nroot = Stack([])```", true));
        assertEquals("root = Stack([])", Fences.clean("root = Stack([])\n", true));
        assertEquals("a = TextContent(\"`x`\")", Fences.clean("a = TextContent(\"`x`\")", true));
        assertEquals("a\n```\nb", Fences.clean("a\n```\nb", false));
        assertEquals("", Fences.clean("```openui\n```", true));
        assertEquals("", Fences.clean("```openui", true));
    }

    @Test
    void holdsBackAPartialFenceUntilItIsComplete() {
        for (String partial : new String[]{"`", "``", "```", "```open", "```openui"})
            assertEquals("", Fences.clean(partial, false), partial);
        for (String tail : new String[]{"\n", "\n`", "\n``", "\n```", "\n```\n"})
            assertEquals("root = Stack([])", Fences.clean("```openui\nroot = Stack([])" + tail, false));
        // A fence cut off by the end of the stream is not complete, so it stays.
        assertEquals("root = Stack([])\n``", Fences.clean("root = Stack([])\n``", true));
    }

    /** The old code cut {@code next.substring(source.length())} from a string that no longer began with source. */
    @Test
    void fenceEndingOnAChunkBoundaryDoesNotCorruptTheDelta() {
        String[] chunks = {"```openui\nroot = Stack([a])\na = Code(\"x\")\n``", "`", "\n"};
        var raw = new StringBuilder();
        var sent = new StringBuilder();
        for (String chunk : chunks) {
            raw.append(chunk);
            sent.append(Fences.clean(raw.toString(), false).substring(sent.length()));
        }
        sent.append(Fences.clean(raw.toString(), true).substring(sent.length()));
        assertEquals("root = Stack([a])\na = Code(\"x\")", sent.toString());
    }
}
