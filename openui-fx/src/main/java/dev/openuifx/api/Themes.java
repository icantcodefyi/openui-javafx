package dev.openuifx.api;

import java.util.List;

/** Design tokens used by both the stylesheet and custom drawings. */
public enum Themes implements Theme {
    LIGHT("#E0482C", "#1A1A18", "#5C5A54", "#FBF9F4", "#CFCABD",
            List.of(
                    "#1A1A18", // ink
                    "#E0482C", // vermilion
                    "#6E6A61", // muted graphite
                    "#B7791F", // ochre
                    "#2F7D4F", // forest ink
                    "#3A5A78", // slate ink
                    "#8A5A44", // sienna
                    "#5C5A54"  // warm gray
            )),
    DARK("#F0603F", "#ECE8DE", "#A8A499", "#1C1C1A", "#3A3934",
            List.of(
                    "#ECE8DE", // paper ink
                    "#F0603F", // vermilion
                    "#969186", // muted graphite
                    "#D89C3C", // ochre
                    "#4DA872", // forest ink
                    "#7BA3C7", // slate ink
                    "#C48A6D", // sienna
                    "#A8A396"  // warm gray
            ));

    public static Themes defaults(Theme theme) {
        return theme != null && theme.dark() ? DARK : LIGHT;
    }

    /** Inline overrides for a view or a separate dialog scene. */
    public static String cssTokens(Theme theme) {
        if (theme == null || theme instanceof Themes) return "";
        StringBuilder css = new StringBuilder();
        token(css, "accent", theme.accent());
        token(css, "fg", theme.foreground());
        token(css, "ink", theme.foreground());
        token(css, "muted", theme.muted());
        token(css, "surface", theme.surface());
        token(css, "border", theme.border());
        // Primary buttons use solid ink in the built-in stylesheets.
        token(css, "ink-solid", theme.accent());
        token(css, "ink-solid-hover", theme.accent() == null ? null : "derive(-oui-accent, -12%)");
        return css.toString();
    }

    private static void token(StringBuilder css, String name, String value) {
        if (value != null) css.append("-oui-").append(name).append(": ").append(value).append(';');
    }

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
