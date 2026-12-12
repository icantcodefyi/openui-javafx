package dev.openuifx.components.support;

import javafx.scene.text.Font;

import java.io.InputStream;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Loads bundled IBM Plex Sans and IBM Plex Mono fonts (SIL OFL 1.1) once via {@link Font#loadFont}.
 * Safe to invoke from any thread before or after FX startup.
 */
public final class ComponentFonts {

    public static final String SANS_FAMILY = "IBM Plex Sans";
    public static final String MONO_FAMILY = "IBM Plex Mono";

    private static final String FONT_BASE = "/dev/openuifx/components/fonts/";
    private static final String[] FONT_FILES = {
            "IBMPlexSans-Regular.ttf",
            "IBMPlexSans-Italic.ttf",
            "IBMPlexSans-Medium.ttf",
            "IBMPlexSans-SemiBold.ttf",
            "IBMPlexSans-Bold.ttf",
            "IBMPlexMono-Regular.ttf",
            "IBMPlexMono-Medium.ttf",
            "IBMPlexMono-SemiBold.ttf",
            "IBMPlexMono-Bold.ttf"
    };

    private static final AtomicBoolean LOADED = new AtomicBoolean(false);

    private ComponentFonts() {}

    /** Loads all bundled IBM Plex font faces once. */
    public static void ensureLoaded() {
        if (!LOADED.compareAndSet(false, true)) return;
        for (String file : FONT_FILES) {
            try (InputStream in = ComponentFonts.class.getResourceAsStream(FONT_BASE + file)) {
                if (in != null) {
                    Font.loadFont(in, 14.0);
                }
            } catch (Exception ignored) {
                // Fall back to system sans/mono if font loading is unavailable
            }
        }
    }
}
