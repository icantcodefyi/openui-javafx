package dev.openuifx.components.support;

import dev.openuifx.api.RenderContext;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.ObjectBinding;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Skin;
import javafx.scene.control.skin.LabelSkin;
import javafx.scene.text.Font;
import javafx.scene.text.FontPosture;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

import java.util.List;
import java.util.regex.Pattern;

/**
 * A label for a short text that react-ui renders with its {@code InlineMarkdownRenderer}: bold,
 * italic, strikethrough, code, links and citations, with block syntax such as a heading marker or
 * a list bullet flattened into the line. Text without Markdown shows as any label does. Text with
 * it shows as runs that take the label's font and text fill from its stylesheet, so each slot keeps
 * its own type and color. {@link #getText()} holds the text without its syntax.
 *
 * <p>While the reply streams, an unclosed marker shows its content as if it were closed, as
 * {@code TextContent} does, and links act once the reply has finished.
 */
public final class MarkdownLabel extends Label {
    private static final Pattern SYNTAX = Pattern.compile("[*_`\\[\\]~<>\\\\!#\\n]|://|www\\.|@|^\\s*([-+]|\\d+[.)])\\s");
    private static final Pattern BLOCK_MARK = Pattern.compile("^\\s{0,3}(#{1,6}(\\s+|$)|>\\s?|[-+*]\\s+|\\d{1,9}[.)]\\s+)");

    private final MarkdownBuilder.ContextRef ref = new MarkdownBuilder.ContextRef();
    private String markdown;
    private boolean held;
    private TextFlow flow;

    public MarkdownLabel() {
        setAccessibleRole(AccessibleRole.TEXT);
    }

    /** The Markdown last set, as written. */
    public String getMarkdown() { return markdown == null ? "" : markdown; }

    /**
     * Shows {@code text} as inline Markdown. Rebuilds only when the text, or whether it is still
     * streaming, changed.
     *
     * @param text the Markdown, or null for none
     * @param ctx  the context links act through, or null
     */
    public void setMarkdown(String text, RenderContext ctx) {
        String value = text == null ? "" : text;
        boolean syntax = !value.isEmpty() && SYNTAX.matcher(value).find();
        boolean streaming = syntax && ctx != null && ctx.isStreaming();
        // An empty or plain string needs no verdict, so the reconciler keeps skipping this node.
        boolean truncated = syntax && !streaming && ctx != null && ctx.isTruncated(value);
        boolean hold = streaming || truncated;
        ref.set(truncated ? null : ctx);
        ref.images = ctx;
        if (value.equals(markdown) && hold == held) return;
        markdown = value;
        held = hold;
        if (!syntax) {
            plain(value);
            return;
        }
        String flat = flatten(value);
        if (hold) flat = MarkdownBuilder.holdBack(flat, true);
        List<Node> runs = MarkdownBuilder.inlineRuns(flat, ref, true);
        if (runs.isEmpty() || runs.size() == 1 && runs.get(0) instanceof Text only
                && only.getStyleClass().equals(List.of("openui-md-text"))) {
            plain(runs.isEmpty() ? "" : ((Text) runs.get(0)).getText());
            return;
        }
        if (flow == null) {
            flow = new TextFlow();
            flow.getStyleClass().add("openui-inline-markdown");
            flow.textAlignmentProperty().bind(textAlignmentProperty());
        }
        for (Node run : runs) style(run, false);
        flow.getChildren().setAll(runs);
        String plain = MarkdownBuilder.stripInlineSyntax(flat, true);
        if (!plain.equals(getText())) setText(plain);
        setGraphic(flow);
        setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
    }

    private void plain(String value) {
        if (getGraphic() != null) {
            setGraphic(null);
            setContentDisplay(ContentDisplay.LEFT);
        }
        if (flow != null) flow.getChildren().clear();
        if (!value.equals(getText())) setText(value);
    }

    /** Binds a run's font, and a plain run's fill, to this label's. Link text keeps the link color. */
    private void style(Node run, boolean link) {
        if (run instanceof Text text) {
            var classes = text.getStyleClass();
            boolean bold = classes.contains("openui-md-bold");
            boolean italic = classes.contains("openui-md-italic");
            boolean linked = link || classes.contains("openui-md-link-text");
            text.fontProperty().bind(font(bold, italic));
            if (!linked) text.fillProperty().bind(textFillProperty());
        } else if (run instanceof Hyperlink hyperlink) {
            hyperlink.fontProperty().bind(font(false, false));
            if (hyperlink.getGraphic() instanceof javafx.scene.Parent graphic) {
                for (Node inner : graphic.getChildrenUnmodifiable()) style(inner, true);
            }
        }
    }

    private ObjectBinding<Font> font(boolean bold, boolean italic) {
        return Bindings.createObjectBinding(() -> derive(getFont(), bold, italic), fontProperty());
    }

    /**
     * The label's font in bold or italic. The bundled weights are families of their own, as in
     * {@code IBM Plex Sans SmBld}, the family the stylesheet uses for strong text.
     */
    static Font derive(Font font, boolean bold, boolean italic) {
        if (!bold && !italic) return font;
        String family = font.getFamily();
        if (bold && !family.contains("SmBld") && !family.contains("Bold")) {
            String base = family.replace(" Medm", "").replace(" Text", "");
            if (Font.getFamilies().contains(base + " SmBld")) family = base + " SmBld";
            else return Font.font(family, FontWeight.BOLD, italic ? FontPosture.ITALIC : FontPosture.REGULAR, font.getSize());
        }
        return italic ? Font.font(family, FontWeight.NORMAL, FontPosture.ITALIC, font.getSize())
                : Font.font(family, font.getSize());
    }

    /**
     * The text as one line, as react-ui renders inline Markdown: headings, quotes and list items
     * lose their markers, lines of a paragraph join with a space and paragraphs with nothing.
     */
    static String flatten(String text) {
        if (text.indexOf('\n') < 0 && !BLOCK_MARK.matcher(text).find()) return text;
        StringBuilder out = new StringBuilder(text.length());
        boolean paragraph = false;
        for (String line : text.replace("\r\n", "\n").split("\n", -1)) {
            if (line.isBlank()) {
                paragraph = false;
                continue;
            }
            var mark = BLOCK_MARK.matcher(line);
            boolean block = mark.find();
            String content = block ? line.substring(mark.end()) : line.strip();
            if (paragraph && !block) out.append(' ');
            out.append(content.strip());
            paragraph = !block || line.stripLeading().startsWith(">");
        }
        return out.toString();
    }

    /** {@code text} as {@link #getText()} shows it once set: without its Markdown syntax. */
    public static String plainText(String text) {
        if (text == null || text.isEmpty()) return "";
        if (!SYNTAX.matcher(text).find()) return text;
        return MarkdownBuilder.stripInlineSyntax(flatten(text), true);
    }

    /** The plain text of {@code first}, and of {@code second} after a comma when it is not empty. */
    public static String joinPlain(String first, String second) {
        String a = plainText(first);
        return second == null || second.isEmpty() ? a : a + ", " + plainText(second);
    }

    @Override
    protected Skin<?> createDefaultSkin() {
        return new FlowSkin(this);
    }

    /** Lays the runs out across the label's width, wrapping as its text would. */
    private static final class FlowSkin extends LabelSkin {
        private final MarkdownLabel label;

        FlowSkin(MarkdownLabel label) {
            super(label);
            this.label = label;
        }

        private TextFlow shown() {
            return label.getGraphic() == label.flow && label.flow != null ? label.flow : null;
        }

        @Override
        protected double computeMinWidth(double height, double top, double right, double bottom, double left) {
            TextFlow flow = shown();
            if (flow == null) return super.computeMinWidth(height, top, right, bottom, left);
            double pref = flow.prefWidth(-1);
            return left + right + (label.isWrapText() ? Math.min(pref, label.getFont().getSize() * 2) : pref);
        }

        @Override
        protected double computePrefWidth(double height, double top, double right, double bottom, double left) {
            TextFlow flow = shown();
            return flow == null ? super.computePrefWidth(height, top, right, bottom, left)
                    : left + right + flow.prefWidth(-1);
        }

        @Override
        protected double computeMinHeight(double width, double top, double right, double bottom, double left) {
            TextFlow flow = shown();
            return flow == null ? super.computeMinHeight(width, top, right, bottom, left)
                    : computePrefHeight(width, top, right, bottom, left);
        }

        @Override
        protected double computePrefHeight(double width, double top, double right, double bottom, double left) {
            TextFlow flow = shown();
            if (flow == null) return super.computePrefHeight(width, top, right, bottom, left);
            double inner = width < 0 || !label.isWrapText() ? -1 : Math.max(0, width - left - right);
            return top + bottom + flow.prefHeight(inner);
        }

        @Override
        protected void layoutChildren(double x, double y, double w, double h) {
            TextFlow flow = shown();
            if (flow == null) {
                super.layoutChildren(x, y, w, h);
                return;
            }
            double height = Math.min(h, flow.prefHeight(w));
            double top = switch (label.getAlignment().getVpos()) {
                case TOP -> 0;
                case BOTTOM -> h - height;
                default -> (h - height) / 2;
            };
            flow.resizeRelocate(x, y + Math.max(0, top), w, height);
        }
    }
}
