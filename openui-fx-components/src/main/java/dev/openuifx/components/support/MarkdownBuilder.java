package dev.openuifx.components.support;

import dev.openuifx.api.RenderContext;
import javafx.scene.Node;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Pure-JavaFX Markdown renderer (no WebView). Supports headings, paragraphs,
 * nested inline bold/italic/code/links/autolinks/citations, nested bullet and
 * numbered lists, blockquotes, horizontal rules, and fenced code blocks.
 * With GFM on, the default, it also renders what {@code remark-gfm} adds: pipe tables,
 * {@code ~~strikethrough~~}, task list items and bare URL, {@code www.} and email autolinks.
 * Hyperlinks route activation (mouse click, Space, Enter) through {@link RenderContext#openUrl}
 * subject to {@link RenderContext#allowsUrl}.
 * <p>The block level lives in {@code MarkdownBlocks}, the inline level in {@code MarkdownInline} and
 * the streaming hold-back in {@code MarkdownHoldBack}.
 */
public final class MarkdownBuilder {

    private static final String PROP_STATE = "openui.markdown.state";

    private MarkdownBuilder() {}

    public static VBox create(String markdown) {
        return create(markdown, null);
    }

    public static VBox create(String markdown, RenderContext ctx) {
        return create(markdown, ctx, true);
    }

    /**
     * Makes a box that renders {@code markdown}, with or without the GitHub Flavored Markdown
     * extensions. react-ui renders {@code TextContent} and inline Markdown with {@code remark-gfm},
     * and {@code MarkDownRenderer}, {@code Callout} and {@code Steps} as plain CommonMark, where
     * tables, {@code ~~strikethrough~~}, task list items and bare URLs stay text.
     *
     * @param markdown the source, or null for none
     * @param ctx      the render context links open through, or null
     * @param gfm      {@code true} for GitHub Flavored Markdown, {@code false} for CommonMark
     * @return the box, which {@link #update} keeps current
     */
    public static VBox create(String markdown, RenderContext ctx, boolean gfm) {
        VBox box = new VBox(6);
        box.getStyleClass().add("openui-markdown");
        state(box).gfm = gfm;
        update(box, markdown, ctx);
        return box;
    }

    public static void update(VBox container, String markdown) {
        MarkdownState state = state(container);
        state.update(container, markdown, state.context);
    }

    public static void update(VBox container, String markdown, RenderContext ctx) {
        state(container).update(container, markdown, ctx);
    }

    /**
     * Turns a single newline inside a paragraph into a line break, as {@code remark-breaks} does
     * for react-ui's {@code TextContent}. Off by default, where the lines join with a space as in
     * CommonMark.
     *
     * @param container a box made by {@link #create}
     * @param breaks    {@code true} to break lines
     */
    public static void setLineBreaks(VBox container, boolean breaks) {
        MarkdownState state = state(container);
        if (state.breaks == breaks) return;
        state.breaks = breaks;
        state.rebuild(container);
    }

    /**
     * Turns the GitHub Flavored Markdown extensions on or off, see {@link #create(String, RenderContext, boolean)}.
     *
     * @param container a box made by {@link #create}
     * @param gfm       {@code true} for GitHub Flavored Markdown, {@code false} for CommonMark
     */
    public static void setGfm(VBox container, boolean gfm) {
        MarkdownState state = state(container);
        if (state.gfm == gfm) return;
        state.gfm = gfm;
        state.rebuild(container);
    }

    private static MarkdownState state(VBox container) {
        return (MarkdownState) container.getProperties().computeIfAbsent(PROP_STATE, k -> new MarkdownState());
    }

    // Offsets in the normalized document, excluding the newline after the block.
    private record Block(MarkdownBlocks.Kind kind, int start, int end) {
        boolean matches(String source, Block old, String previous) {
            int length = end - start;
            return kind == old.kind && length == old.end - old.start
                    && source.regionMatches(start, previous, old.start, length);
        }
    }

    /**
     * The context links act through, which is null while the source string is cut off, and the one
     * images load through. A Markdown image's URL is whole once its closing parenthesis arrives, so
     * images use the context even in a cut-off string.
     */
    static final class ContextRef extends AtomicReference<RenderContext> {
        volatile RenderContext images;
    }

    private static final class MarkdownState {
        final ContextRef ctxRef = new ContextRef();
        // Each entry describes the child at the same index. Leave retained children attached.
        final List<Block> blocks = new ArrayList<>();
        // The source last rendered, after any hold-back, and the text it came from.
        String previous;
        String input;
        RenderContext context;
        boolean blocked;
        boolean breaks;
        boolean gfm = true;

        void update(VBox box, String markdown, RenderContext ctx) {
            context = ctx;
            // Extracted URLs no longer share the source string's truncation identity.
            boolean wasBlocked = blocked;
            // An empty string shows nothing, cut off or not. Not asking about it matters: a component
            // builds its box from "" before its real text, and the reconciler cannot skip a node on
            // the next frame when it asked about a string its props do not hold.
            boolean truncated = ctx != null && markdown != null && !markdown.isEmpty() && ctx.isTruncated(markdown);
            blocked = truncated || (ctx != null && ctx.isStreaming());
            ctxRef.set(truncated ? null : ctx);
            ctxRef.images = ctx;
            input = markdown;
            String source = markdown == null ? "" : markdown.replace("\r\n", "\n");
            // The text may still grow: a marker it opened at the end may close in the next chunk.
            if (blocked) source = MarkdownHoldBack.holdBack(source, gfm);
            boolean refreshImages = wasBlocked != blocked && source.contains("![");
            if (!refreshImages && source.equals(previous)) return;

            var children = box.getChildren();
            if (children.size() != blocks.size()) {
                children.clear();
                blocks.clear();
            }
            int index = refreshImages ? 0 : restartIndex(source);
            int offset = index == 0 ? 0 : blocks.get(index).start;
            List<Node> additions = new ArrayList<>();
            String[] lines = source.isBlank() ? new String[0] : source.substring(offset).split("\n", -1);
            for (int i = 0; i < lines.length; ) {
                MarkdownBlocks.Kind kind = MarkdownBlocks.kindAt(lines, i, gfm);
                int next = MarkdownBlocks.blockEnd(lines, i, kind, gfm);
                int start = offset;
                for (int j = i; j < next; j++) offset += lines[j].length() + 1;
                if (kind != MarkdownBlocks.Kind.BLANK) {
                    Block block = new Block(kind, start, offset - 1);
                    if (index == blocks.size()) {
                        additions.add(MarkdownBlocks.renderBlock(lines, i, next, kind, ctxRef, breaks, gfm));
                        blocks.add(block);
                    } else {
                        Block old = blocks.set(index, block);
                        if (!block.matches(source, old, previous)
                                || (refreshImages && source.substring(start, block.end()).contains("!["))) {
                            children.set(index, MarkdownBlocks.renderBlock(lines, i, next, kind, ctxRef, breaks, gfm));
                        }
                    }
                    index++;
                }
                i = next;
            }
            if (index < blocks.size()) {
                blocks.subList(index, blocks.size()).clear();
                children.remove(index, children.size());
            }
            if (!additions.isEmpty()) children.addAll(additions);
            previous = source;
        }

        /** Renders every block again, after a setting that changes how all of them parse. */
        void rebuild(VBox box) {
            if (previous == null) return;
            previous = null;
            box.getChildren().clear();
            blocks.clear();
            update(box, input, context);
        }

        private int restartIndex(String source) {
            if (previous == null || blocks.isEmpty()) return 0;
            // Text that streams in appends. A held-back tail can also change, but only in the last block.
            if (!source.startsWith(previous) && !sharesPrefix(source, previous, blocks.get(blocks.size() - 1).start)) {
                return 0;
            }
            // Appending can change the last line and, via table lookahead, the line
            // before it. Include the preceding block too in case they merge into it.
            // A blank line between blocks stops both lookahead and continuation.
            int last = blocks.size() - 1;
            int index = last;
            while (index > 0 && last - index < 2
                    && blocks.get(index - 1).end + 1 == blocks.get(index).start) {
                index--;
            }
            return index;
        }
    }

    private static boolean sharesPrefix(String a, String b, int length) {
        return a.length() >= length && b.length() >= length && a.regionMatches(0, b, 0, length);
    }
}
