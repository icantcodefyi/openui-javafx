package dev.openuifx.components.support;

import javafx.animation.PauseTransition;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;

/**
 * The highlighted code listing with a language strip and a copy button. The {@code CodeBlock}
 * component and fenced code in Markdown both use it, as react-ui's MarkDownRenderer renders fenced
 * code with its CodeBlock.
 */
public final class CodeBlockView {

    private static final String LANG = "openui.code.lang";
    private static final String BODY = "openui.code.body";
    private static final String COPY = "openui.code.copy";
    private static final String COPIED = "openui.code.copied";
    private static final String COPY_NAME = "openui.code.copyName";

    private CodeBlockView() {}

    /** Makes an empty listing; fill it with {@link #update}. */
    public static VBox create() {
        VBox box = new VBox(0);
        box.getStyleClass().add("openui-codeblock");

        Label langLbl = new Label();
        langLbl.getStyleClass().add("openui-codeblock-lang");
        Region spacer = new Region();
        AccessibilitySupport.markDecorative(spacer);
        HBox.setHgrow(spacer, Priority.ALWAYS);

        TextFlow body = new TextFlow();
        body.getStyleClass().add("openui-codeblock-text");
        body.setMinHeight(Region.USE_PREF_SIZE);
        body.setMaxWidth(Double.MAX_VALUE);

        Button copyBtn = new Button("Copy");
        copyBtn.getStyleClass().add("openui-codeblock-copy");
        copyBtn.setAccessibleText("Copy code");
        copyBtn.setOnAction(e -> {
            try {
                ClipboardContent cc = new ClipboardContent();
                cc.putString(body.getAccessibleText());
                Clipboard.getSystemClipboard().setContent(cc);
            } catch (Exception ignored) {
                return; // headless environment without clipboard
            }
            showCopied(copyBtn);
        });

        HBox header = new HBox(8, langLbl, spacer, copyBtn);
        header.getStyleClass().add("openui-codeblock-header");
        header.setAlignment(Pos.CENTER_LEFT);

        box.getChildren().addAll(header, body);
        box.getProperties().put(LANG, langLbl);
        box.getProperties().put(BODY, body);
        box.getProperties().put(COPY, copyBtn);
        return box;
    }

    /** Shows {@code code} in {@code language}, keeping the text runs that did not change. */
    public static boolean update(VBox box, String language, String code) {
        if (!(box.getProperties().get(LANG) instanceof Label langLbl)
                || !(box.getProperties().get(BODY) instanceof TextFlow body)) return false;
        boolean languageChanged = !language.equals(langLbl.getText());
        ComponentSupport.setText(langLbl, language);
        AccessibilitySupport.setAccessibleText(langLbl, language);
        if (languageChanged || !code.equals(body.getAccessibleText())) {
            highlight(body, language, code);
            body.setAccessibleText(code);
        }
        body.setAccessibleRole(AccessibleRole.TEXT);
        body.setAccessibleRoleDescription(language + " code block");
        if (box.getProperties().get(COPY) instanceof Button copyBtn) {
            // What was copied is no longer what the block shows, or was copied before it finished.
            clearCopied(copyBtn);
            copyBtn.getProperties().put(COPY_NAME, "Copy " + language + " code");
            AccessibilitySupport.setAccessibleText(copyBtn, "Copy " + language + " code");
        }
        return true;
    }

    /**
     * Shows "Copied!" for a moment. As react-ui's CodeBlock swaps its icon and label, the
     * confirmation is a graphic over the button's own text, which stays "Copy": it is feedback on a
     * click, not part of what the program renders.
     */
    private static void showCopied(Button copyBtn) {
        clearCopied(copyBtn);
        Label done = new Label("Copied!");
        done.getStyleClass().add("openui-codeblock-copied");
        copyBtn.setGraphic(done);
        copyBtn.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        copyBtn.setAccessibleText("Copied to clipboard");
        PauseTransition pause = new PauseTransition(Duration.seconds(1.5));
        pause.setOnFinished(e -> clearCopied(copyBtn));
        copyBtn.getProperties().put(COPIED, pause);
        pause.play();
    }

    private static void clearCopied(Button copyBtn) {
        if (!(copyBtn.getProperties().remove(COPIED) instanceof PauseTransition pause)) return;
        pause.stop();
        copyBtn.setGraphic(null);
        copyBtn.setContentDisplay(ContentDisplay.LEFT);
        copyBtn.setAccessibleText((String) copyBtn.getProperties().getOrDefault(COPY_NAME, "Copy code"));
    }

    private static void highlight(TextFlow body, String language, String code) {
        var children = body.getChildren();
        var tokens = CodeTokenizer.tokenize(language, code);
        List<Text> appended = new ArrayList<>();
        // Keep existing runs attached, including an unfinished token growing at the end.
        for (int i = 0; i < tokens.size(); i++) {
            var token = tokens.get(i);
            String style = "openui-code-" + token.kind();
            if (i >= children.size()) {
                Text text = new Text(token.text());
                text.getStyleClass().add(style);
                appended.add(text);
            } else {
                Text text = (Text) children.get(i);
                if (!text.getText().equals(token.text())) text.setText(token.text());
                if (!text.getStyleClass().contains(style)) text.getStyleClass().setAll(style);
            }
        }
        if (!appended.isEmpty()) children.addAll(appended);
        if (children.size() > tokens.size()) children.remove(tokens.size(), children.size());
    }
}
