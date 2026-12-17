package dev.openuifx.api;

/**
 * Colors shared by the stylesheet and by renderers that draw in code. Pass a custom
 * implementation to {@code OpenUIView.setTheme}. Each color is a CSS color string.
 *
 * <pre>{@code
 * record Brand() implements Theme {
 *     public String accent() { return "#0B6E4F"; }
 *     public String foreground() { return "#14213D"; }
 *     public String muted() { return "#5C677D"; }
 *     public String surface() { return "#FFFFFF"; }
 *     public String border() { return "#D9DDE3"; }
 *     public List<String> palette() { return List.of("#0B6E4F", "#F2A541", "#3A5A78"); }
 *     public boolean dark() { return false; }
 * }
 * view.setTheme(new Brand());
 * }</pre>
 *
 * @see Themes
 */
public interface Theme {
    /**
     * Returns the accent color, used for primary buttons and highlights.
     *
     * @return a CSS color
     */
    String accent();

    /**
     * Returns the text color.
     *
     * @return a CSS color
     */
    String foreground();

    /**
     * Returns the color for secondary text.
     *
     * @return a CSS color
     */
    String muted();

    /**
     * Returns the background of cards and dialogs.
     *
     * @return a CSS color
     */
    String surface();

    /**
     * Returns the color of borders and separators.
     *
     * @return a CSS color
     */
    String border();

    /**
     * Returns the categorical palette for chart series, in order.
     *
     * @return CSS colors
     */
    java.util.List<String> palette();

    /**
     * Tells whether this is a dark theme.
     *
     * @return {@code true} for dark backgrounds
     */
    boolean dark();
}
