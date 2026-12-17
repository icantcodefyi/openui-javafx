package dev.openuifx.components;

import dev.openuifx.ChatLibrary;
import dev.openuifx.OpenUIView;
import dev.openuifx.api.*;
import dev.openuifx.components.layout.LayoutComponents;
import dev.openuifx.components.support.AccessibilitySupport;
import dev.openuifx.components.support.MarkdownBuilder;
import dev.openuifx.components.support.ViewportVBox;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static dev.openuifx.components.support.ComponentSupport.*;

/**
 * JavaFX renderers for the chat catalog, where every reply has a {@code Card} root.
 *
 * <pre>{@code
 * OpenUIView chat = ChatComponents.createView();
 * chat.setAssistantListener((message, context, form) -> sendToModel(message));
 * // System prompt for the model: ChatLibrary.prompt()
 * }</pre>
 */
public final class ChatComponents {
    private ChatComponents() {}

    /**
     * Creates a view that parses the chat library and renders it with these components.
     * Same as {@code new OpenUIView(ChatLibrary.load(), createRegistry())}.
     *
     * @return a new, empty view; call it on the JavaFX application thread
     * @since 0.4.5
     */
    public static OpenUIView createView() {
        return new OpenUIView(ChatLibrary.load(), createRegistry());
    }

    /**
     * Returns a new registry with the 84 chat components: 80 shared with the standard
     * registry, without {@code Stack} and {@code Modal}, plus the chat card, text, sections
     * and follow-ups.
     *
     * @return a registry the caller may extend
     */
    public static ComponentRegistry createRegistry() {
        var standard = StandardComponents.createRegistry();
        var chat = new ComponentRegistry();
        for (String name : ChatLibrary.load().getComponentNames()) {
            standard.get(name).ifPresent(component -> chat.register(name, component));
        }
        return chat.register("Card", new ChatCard())
                .register("TextContent", new ChatText())
                .register("FollowUpBlock", new FollowUps())
                .register("FollowUpItem", new Suggestion())
                .register("SectionBlock", new Sections())
                .register("SectionItem", new SectionItem());
    }

    private static void enableEnter(ButtonBase button) {
        button.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ENTER) {
                button.fire();
                event.consume();
            }
        });
    }

    private static final class ChatText implements FxComponent {
        public Node create(UINode node, RenderContext ctx) {
            var box = MarkdownBuilder.create("", ctx);
            update(box, node, ctx);
            return box;
        }

        public boolean update(Node existing, UINode node, RenderContext ctx) {
            MarkdownBuilder.update((VBox) existing, str(node.props(), "text"), ctx);
            setVariantClass(existing, "openui-text-", str(node.props(), "size", "default"),
                    "small", "default", "large", "small-heavy", "large-heavy");
            return true;
        }
    }

    private static final class ChatCard implements FxComponent {
        public Node create(UINode node, RenderContext ctx) {
            var title = new Label("Sources");
            title.getStyleClass().add("openui-accordion-title");
            var content = new ViewportVBox();
            content.setSpacing(12);
            var card = new VBox(12, content, new VBox(4, title));
            card.getStyleClass().addAll("openui-card", "openui-card-card", "openui-card-inner");
            update(card, node, ctx);
            return card;
        }

        public boolean update(Node existing, UINode node, RenderContext ctx) {
            var card = (VBox) existing;
            var content = (ViewportVBox) card.getChildren().get(0);
            var sources = (VBox) card.getChildren().get(1);
            var rendered = node.props().children("children").stream()
                    .map(ctx::render).filter(java.util.Objects::nonNull).toList();
            content.setLogicalChildren(LayoutComponents.holdPendingSlots(content, node, "children", rendered, ctx));
            int count = 0;
            for (Object entry : node.props().list("sources")) {
                if (!(entry instanceof Map<?, ?> source)) continue;
                if (++count == sources.getChildren().size()) {
                    var sourceLink = new Hyperlink();
                    sourceLink.getStyleClass().add("openui-md-link");
                    enableEnter(sourceLink);
                    sources.getChildren().add(sourceLink);
                }
                var link = (Hyperlink) sources.getChildren().get(count);
                String url = source.get("url") instanceof String s ? s : "";
                String title = source.get("title") instanceof String s ? s : "";
                String name = source.get("sourceName") instanceof String s ? s : "";
                String label = title.isBlank() ? name : name.isBlank() ? title : title + " · " + name;
                link.setText("[" + count + "]" + (label.isBlank() ? "" : " " + label));
                link.setWrapText(true);
                link.setDisable(ctx.isStreaming() || ctx.isTruncated(url) || !ctx.allowsUrl(url));
                link.setOnAction(link.isDisable() ? null : event -> ctx.openUrl(url));
            }
            sources.getChildren().remove(count + 1, sources.getChildren().size());
            sources.setManaged(count > 0);
            sources.setVisible(count > 0);
            // Walk the logical children: the column detaches rows outside the viewport, and a lookup on the
            // column itself would only reach the attached ones.
            for (Node row : content.getLogicalChildren()) {
                for (Node child : row.lookupAll(".openui-md-citation")) {
                    if (child instanceof Label cite) connectCitation(cite, sources);
                }
            }
            return true;
        }

        private void connectCitation(Label cite, VBox sources) {
            int index;
            try {
                index = Integer.parseInt(cite.getText());
            } catch (NumberFormatException invalid) {
                return;
            }
            Hyperlink link = index > 0 && index < sources.getChildren().size()
                    ? (Hyperlink) sources.getChildren().get(index) : null;
            boolean active = link != null && !link.isDisabled();
            cite.setAccessibleRole(active ? AccessibleRole.HYPERLINK : AccessibleRole.TEXT);
            cite.setAccessibleText(link == null ? cite.getText() : link.getText());
            cite.setFocusTraversable(active);
            cite.setOnMouseClicked(active ? event -> link.fire() : null);
            AccessibilitySupport.installKeyboardActivation(cite, active ? link::fire : null);
        }
    }

    private static final class FollowUps implements FxComponent {
        public Node create(UINode node, RenderContext ctx) {
            var heading = new Label("Related Queries");
            heading.getStyleClass().add("openui-accordion-title");
            var box = new VBox(8, heading, new VBox(6));
            update(box, node, ctx);
            return box;
        }

        public boolean update(Node existing, UINode node, RenderContext ctx) {
            var items = (VBox) ((VBox) existing).getChildren().get(1);
            reconcileChildren(items.getChildren(), node.props().children("items"), ctx);
            return true;
        }
    }

    private static final class Suggestion implements FxComponent {
        public Node create(UINode node, RenderContext ctx) {
            var button = new Button();
            button.getStyleClass().addAll("openui-btn", "openui-btn-secondary", "openui-follow-up-item");
            enableEnter(button);
            button.setWrapText(true);
            button.setMnemonicParsing(false);
            button.setMaxWidth(Double.MAX_VALUE);
            update(button, node, ctx);
            return button;
        }

        public boolean update(Node existing, UINode node, RenderContext ctx) {
            var button = (Button) existing;
            String text = str(node.props(), "text");
            button.setText(text);
            button.setAccessibleText(text);
            button.setDisable(ctx.isStreaming() || ctx.isTruncated(text) || text.isBlank());
            button.setOnAction(event -> ctx.sendMessage(text));
            return true;
        }
    }

    private static final class SectionList extends VBox {
        final Set<String> open = new HashSet<>();
        boolean interacted;
        boolean streaming;
        int previousSize;
    }

    private static final class Sections implements FxComponent {
        public Node create(UINode node, RenderContext ctx) {
            var list = new SectionList();
            list.addEventHandler(RenderContext.FIELD_EDIT, event -> list.interacted = true);
            list.getStyleClass().add("openui-accordion");
            update(list, node, ctx);
            return list;
        }

        public boolean update(Node existing, UINode node, RenderContext ctx) {
            var list = (SectionList) existing;
            if (panelHasFocus(list, "openui-accordion-body")) list.interacted = true;
            var items = node.props().children("sections");
            boolean foldable = !Boolean.FALSE.equals(node.props().bool("isFoldable"));
            // References have stable keys even when earlier siblings arrive late.
            if (list.streaming) {
                var selected = new HashSet<String>();
                for (Node child : list.getChildren()) {
                    if (child instanceof Section section && list.open.contains(section.value)) selected.add(section.key);
                }
                list.open.clear();
                for (UINode item : items) {
                    if (selected.contains(item.key())) list.open.add(str(item.props(), "value"));
                }
            }
            if (!list.interacted && !items.isEmpty()) {
                if (ctx.isStreaming() && items.size() > list.previousSize) {
                    list.open.add(str(items.get(items.size() - 1).props(), "value"));
                } else if (list.open.isEmpty() || (list.streaming && !ctx.isStreaming())) {
                    list.open.clear();
                    list.open.add(str(items.get(0).props(), "value"));
                }
            }
            list.streaming = ctx.isStreaming();
            list.previousSize = items.size();
            reconcileChildren(list.getChildren(), items, ctx);
            for (Node child : list.getChildren()) {
                if (child instanceof Section section) section.configure(list, foldable);
            }
            return true;
        }
    }

    private static final class Section extends VBox {
        final ToggleButton toggle = new ToggleButton();
        final Label heading = new Label();
        final VBox body = new VBox();
        String key;
        String value;

        Section() {
            getStyleClass().add("openui-accordion-item");
            toggle.getStyleClass().addAll("openui-accordion-trigger", "openui-accordion-title");
            enableEnter(toggle);
            toggle.setMaxWidth(Double.MAX_VALUE);
            toggle.setWrapText(true);
            toggle.setMnemonicParsing(false);
            heading.getStyleClass().add("openui-accordion-title");
            heading.setWrapText(true);
            body.getStyleClass().add("openui-accordion-body");
            getChildren().addAll(toggle, body);
        }

        void configure(SectionList list, boolean foldable) {
            Node header = foldable ? toggle : heading;
            if (getChildren().get(0) != header) getChildren().set(0, header);
            expand(!foldable || list.open.contains(value));
            toggle.setOnAction(event -> {
                list.interacted = true;
                if (toggle.isSelected()) list.open.add(value);
                else list.open.remove(value);
                expand(toggle.isSelected());
            });
        }

        void expand(boolean expanded) {
            toggle.setSelected(expanded);
            toggle.setText((expanded ? "▾  " : "▸  ") + heading.getText());
            setStyleFlag(toggle, "openui-accordion-trigger-open", expanded);
            body.setVisible(expanded);
            body.setManaged(expanded);
        }
    }

    private static final class SectionItem implements FxComponent {
        public Node create(UINode node, RenderContext ctx) {
            var section = new Section();
            update(section, node, ctx);
            return section;
        }

        public boolean update(Node existing, UINode node, RenderContext ctx) {
            var section = (Section) existing;
            section.key = node.key();
            section.value = str(node.props(), "value");
            section.heading.setText(str(node.props(), "trigger"));
            section.toggle.setAccessibleText(section.heading.getText());
            reconcileChildren(section.body.getChildren(), node.props().children("content"), ctx);
            return true;
        }
    }
}
