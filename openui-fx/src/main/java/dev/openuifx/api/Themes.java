package dev.openuifx.api;

import java.util.List;

/** Design tokens used by both the stylesheet and custom drawings. */
public enum Themes implements Theme {
    LIGHT("#2563eb", "#0f172a", "#64748b", "#ffffff", "#e2e8f0",
            List.of("#2563eb", "#008a83", "#e79431", "#9762cc", "#d95867", "#369ac9")),
    DARK("#3b82f6", "#f8fafc", "#94a3b8", "#131c31", "#25334a",
            List.of("#3b82f6", "#54cdbd", "#ffc074", "#c799ff", "#ff8897", "#67ccff"));

    private final String accent, foreground, muted, surface, border;
    private final List<String> palette;

    Themes(String accent, String foreground, String muted, String surface, String border, List<String> palette) {
        this.accent = accent;
        this.foreground = foreground;
        this.muted = muted;
        this.surface = surface;
        this.border = border;
        this.palette = palette;
    }

    public String accent() { return accent; }
    public String foreground() { return foreground; }
    public String muted() { return muted; }
    public String surface() { return surface; }
    public String border() { return border; }
    public List<String> palette() { return palette; }
    public boolean dark() { return this == DARK; }
}
