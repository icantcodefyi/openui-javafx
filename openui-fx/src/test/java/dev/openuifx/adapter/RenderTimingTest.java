package dev.openuifx.adapter;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Wall-clock bounds for the shared-subtree frames in {@link RenderBoundaryTest}, which checks
 * their behaviour. These measure time, so a busy machine can fail them: {@code ./gradlew timingTest}
 * runs them apart from the build.
 */
@Tag("timing")
class RenderTimingTest {
    // Shared desktop CI runners take up to about 1.4 s for this linear work.
    private static final long LIMIT = 5_000_000_000L;

    @Test void sharedEmptySubtreesRenderInSeconds() throws Exception {
        long elapsed = RenderBoundaryTest.sharedEmptySubtreeFrames();
        assertTrue(elapsed < LIMIT, "two frames took " + elapsed / 1_000_000 + " ms");
    }

    @Test void sharedDataSubtreesConvertInSeconds() throws Exception {
        long elapsed = RenderBoundaryTest.sharedDataSubtreeFrame();
        assertTrue(elapsed < LIMIT, "frame and conversions took " + elapsed / 1_000_000 + " ms");
    }
}
