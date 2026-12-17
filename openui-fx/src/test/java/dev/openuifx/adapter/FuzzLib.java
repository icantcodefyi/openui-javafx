package dev.openuifx.adapter;

import com.openui.lang.Library;
import dev.openuifx.ChatLibrary;
import dev.openuifx.StandardLibrary;
import dev.openuifx.api.*;
import dev.openuifx.components.ChatComponents;
import dev.openuifx.components.StandardComponents;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;

import java.util.Map;
import java.util.Objects;

/** Library and registry pairs the fuzzer renders with. */
enum FuzzLib {
    STANDARD, CHAT, FIXTURES;

    private static final Library STANDARD_LIBRARY = StandardLibrary.load();
    private static final Library CHAT_LIBRARY = ChatLibrary.load();

    Library library() {
        return switch (this) {
            case STANDARD -> STANDARD_LIBRARY;
            case CHAT -> CHAT_LIBRARY;
            case FIXTURES -> Fixtures.LIBRARY;
        };
    }

    /** A fresh registry whose components record the UINode each node last rendered. */
    ComponentRegistry registry(Map<Node, UINode> rendered) {
        ComponentRegistry base = switch (this) {
            case STANDARD -> StandardComponents.createRegistry();
            case CHAT -> ChatComponents.createRegistry();
            case FIXTURES -> {
                var registry = new ComponentRegistry();
                for (String name : Fixtures.LIBRARY.getComponentNames())
                    registry.register(name, new StreamingTortureTest.GenericRenderer());
                registry.register("Input", new FixtureInput()).register("Button", new FixtureButton());
                yield registry;
            }
        };
        var tracked = new ComponentRegistry();
        base.all().forEach((type, component) -> tracked.register(type, new FxComponent() {
            @Override public Node create(UINode ui, RenderContext ctx) {
                return remember(component.create(ui, ctx), ui);
            }
            @Override public Node recreate(Node previous, UINode ui, RenderContext ctx) {
                return remember(component.recreate(previous, ui, ctx), ui);
            }
            @Override public void skipped(Node existing, UINode ui) {
                component.skipped(existing, ui);
                rendered.put(existing, ui);
            }
            @Override public boolean update(Node existing, UINode ui, RenderContext ctx) {
                boolean reused = component.update(existing, ui, ctx);
                if (reused) rendered.put(existing, ui);
                return reused;
            }
            private Node remember(Node node, UINode ui) {
                if (node != null) rendered.put(node, ui);
                return node;
            }
        }));
        return tracked;
    }

    /** The conformance fixtures' Input(name, placeholder, value, rules). */
    private static final class FixtureInput implements FxComponent {
        public Node create(UINode ui, RenderContext ctx) {
            var input = new TextField();
            input.textProperty().addListener((obs, old, text) -> {
                if (input.getProperties().containsKey("syncing")) return;
                input.getProperties().put("stored", text);
                var props = (Props) input.getUserData();
                var context = (RenderContext) input.getProperties().get("context");
                var binding = props.binding("value");
                String name = props.string("name");
                // Like the standard fields (FieldState), an edit waits while streaming for its complete name or binding.
                boolean provisionalName = context.isStreaming() && context.isProvisional(name);
                if (context.isStreaming() && (provisionalName || binding == null || context.isProvisional(binding.stateName())))
                    context.deferEdit(name, provisionalName || binding != null, text);
                else if (binding != null) context.write(binding, text);
                else context.form().setValue(name, text);
            });
            update(input, ui, ctx);
            return input;
        }

        public boolean update(Node existing, UINode ui, RenderContext ctx) {
            var input = (TextField) existing;
            var p = ui.props();
            input.setUserData(p);
            String name = p.string("name");
            if (name == null) return true;
            input.getProperties().put("context", ctx);
            ctx.form().registerField(name, p.raw("rules"));
            var binding = p.binding("value");
            boolean partial = binding != null && ctx.isProvisional(binding.stateName());
            var draft = ctx.resolveEdit(name, binding, ctx.isStreaming() && ctx.isProvisional(name) || partial, v -> v);
            if (draft != null && draft.commit()) {
                if (binding != null) ctx.write(binding, draft.value());
                else ctx.form().setValue(name, draft.value());
            }
            String text = Objects.toString(draft != null ? draft.value()
                    : binding == null ? ctx.form().value(name) : ctx.read(binding), "");
            // Like the standard fields (TextState), a focused field skips only the echo of what it last
            // stored: a newer value, such as a host write after the typing, replaces the text.
            boolean echo = input.isFocused() && text.equals(input.getProperties().get("stored"));
            if (!echo && !text.equals(input.getText())) {
                input.getProperties().put("syncing", true);
                input.setText(text);
                input.getProperties().remove("syncing");
            }
            input.getProperties().put("stored", text);
            return true;
        }
    }

    private static final class FixtureButton implements FxComponent {
        public Node create(UINode ui, RenderContext ctx) {
            var button = new Button();
            update(button, ui, ctx);
            return button;
        }

        public boolean update(Node existing, UINode ui, RenderContext ctx) {
            var button = (Button) existing;
            button.setText(ui.props().string("label"));
            button.setOnAction(e -> ctx.dispatch(ui.props().action("action")));
            return true;
        }
    }
}
