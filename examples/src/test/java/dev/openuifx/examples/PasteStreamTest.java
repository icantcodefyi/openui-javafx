package dev.openuifx.examples;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PasteStreamTest {
    private static final long SECOND = 1_000_000_000L;

    private static List<String> due(PasteStream stream, long now) {
        stream.tick(now);
        var pieces = new ArrayList<String>();
        for (String piece; (piece = stream.next()) != null; ) pieces.add(piece);
        return pieces;
    }

    @Test
    void singleCharactersArriveAtTheChosenRate() {
        var stream = new PasteStream("abcdefgh", 1, 20);
        assertEquals(List.of("a"), due(stream, 0));
        assertEquals(List.of("b", "c"), due(stream, SECOND / 10));
        stream.pace(1, 100);
        assertEquals(List.of("d", "e"), due(stream, SECOND / 10 + SECOND / 50));
        assertEquals("abcde", stream.sent());
    }

    @Test
    void chunksKeepTheirSizeAndTheRemainderFinishes() {
        var stream = new PasteStream("abcdefghij", 4, 100);
        var pieces = new ArrayList<String>();
        for (long now = 0; !stream.done() && now < SECOND; now += SECOND / 60) pieces.addAll(due(stream, now));
        assertEquals(List.of("abcd", "efgh", "ij"), pieces);
        assertEquals(1, stream.fraction());
        assertNull(stream.next());
    }

    @Test
    void aStalledFrameDoesNotDumpTheProgram() {
        var stream = new PasteStream("x".repeat(1000), 1, 100);
        due(stream, 0);
        assertEquals(25, due(stream, 60 * SECOND).size());
    }

    @Test
    void neverSplitsASurrogatePair() {
        var stream = new PasteStream("a\uD83D\uDE00b", 1, 1000);
        var pieces = new ArrayList<String>();
        for (long now = 0; !stream.done(); now += SECOND / 60) pieces.addAll(due(stream, now));
        assertEquals(List.of("a", "\uD83D\uDE00", "b"), pieces);
    }
}
