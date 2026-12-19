package dev.openuifx.components.support;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeout;

class MarkdownHoldBackTest {
    @Test void nestedMarkersCloseOnlyAroundVisibleContent() {
        assertEquals("", MarkdownHoldBack.holdBack("**[", true));
        assertEquals("**text**", MarkdownHoldBack.holdBack("**[text]", true));
        assertEquals("**[text](url)**", MarkdownHoldBack.holdBack("**[text](url", true));
        assertEquals("don`t ``a`` **text**", MarkdownHoldBack.holdBack("don`t ``a`` **text", true));
    }

    @Tag("timing")
    @Test void longStreamsAndUnmatchedDelimitersStayWithinBudget() {
        String source = "**" + "x".repeat(10_000);
        // Unmatched closing brackets must not walk the stack of emphasis openers each time.
        String unmatched = "*x ".repeat(50_000) + "]".repeat(50_000);
        assertTimeout(Duration.ofSeconds(5), () -> {
            for (int end = 3; end <= source.length(); end++) {
                String prefix = source.substring(0, end);
                assertEquals(prefix + "**", MarkdownHoldBack.holdBack(prefix, true));
            }
            assertEquals(unmatched + "*".repeat(50_000), MarkdownHoldBack.holdBack(unmatched, true));
        });
    }
}
