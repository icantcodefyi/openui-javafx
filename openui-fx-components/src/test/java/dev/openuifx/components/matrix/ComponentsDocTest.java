package dev.openuifx.components.matrix;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Writes docs/components.md from the library schema, the prop matrix and the gallery examples,
 * and fails when the checked-in page no longer matches. Refresh it with
 * {@code ./gradlew :openui-fx-components:test --tests '*ComponentsDocTest' -Popenui.updateDocs}.
 */
class ComponentsDocTest {

    static final Path DOC = Path.of(System.getProperty("openui.componentsDoc", "../docs/components.md"));

    @Test
    void componentsPageIsCurrent() throws Exception {
        String page = page();
        if (Boolean.getBoolean("openui.updateDocs") || !Files.exists(DOC)) {
            Files.createDirectories(DOC.getParent());
            Files.writeString(DOC, page);
            return;
        }
        assertEquals(page, Files.readString(DOC), "docs/components.md is out of date; rerun with -Popenui.updateDocs");
    }

    static String page() {
        Map<String, Matrix.Case> cases = new LinkedHashMap<>();
        for (Matrix.Case c : ComponentPropMatrixTest.cases()) cases.put(c.id(), c);
        Map<String, Gallery.Example> shownIn = new LinkedHashMap<>();
        for (Gallery.Example e : Gallery.examples()) {
            for (String name : e.names()) shownIn.putIfAbsent((e.chat() ? "chat:" : "") + name, e);
        }

        StringBuilder md = new StringBuilder();
        md.append("""
                # Components

                OpenUI/FX renders the 82 components of the OpenUI standard library (openui-lang 1.3.0) \
                and the six components the chat library draws itself. This page lists every prop of \
                every component, the test that checks it, and a picture of the component's example in \
                the light and dark themes.

                <picture>
                  <source media="(prefers-color-scheme: dark)" srcset="media/components-dark.png">
                  <source media="(prefers-color-scheme: light)" srcset="media/components-light.png">
                  <img alt="Contact sheet of all 82 standard OpenUI components" src="media/components-light.png" width="880">
                </picture>

                All 82 standard components rendered headlessly in [light](media/components-light.png) and [dark](media/components-dark.png) themes.

                ## How this page is checked

                - `ComponentPropMatrixTest` renders each listed value of each prop from OpenUI source and \
                checks the JavaFX result: text, style classes, chart data, accessible text, and for \
                controls the action, state or form value that a click, edit, selection or toggle \
                produces. Its `render` tests mount every value fresh. Its `update` tests change the \
                value on a mounted view, then change it back, and check that the reconciler kept the \
                same JavaFX node. Nested fields of object props, such as `rows[].left`, have rows of \
                their own.
                - `GallerySweepTest` streams the example of every component one character at a time and \
                checks that nothing throws and that each node keeps its JavaFX node once its type is \
                known. It also checks that every focusable control has an accessible name and role, \
                and that every chart and image describes itself to a screen reader.
                - `ComponentsDocTest` writes this page from the library schema and the test cases, and \
                fails when the file is out of date. To refresh it, run \
                `./gradlew :openui-fx-components:test --tests '*ComponentsDocTest' -Popenui.updateDocs`.
                - `./gradlew :examples:componentGallery` renders the pictures headless into \
                `docs/components/`. The examples live in \
                `examples/src/main/resources/dev/openuifx/examples/gallery.openui` and \
                `chat-gallery.openui`.

                In the tables, the test column names the case in `ComponentPropMatrixTest` and how many \
                values it tries. A few props pick a different JavaFX control, for example a row Stack \
                is an `HBox` and a column Stack a `VBox`. Changing those swaps the control, and their \
                children keep their nodes. Props marked as initial values seed a control once, like an \
                HTML default value, and later changes leave what the user chose.

                """);

        int[] standard = {0, 0};
        int[] chat = {0, 0};
        Map<String, List<Spec.Component>> groups = new LinkedHashMap<>();
        for (Spec.Component comp : Spec.STANDARD.values()) {
            groups.computeIfAbsent(comp.group().isEmpty() ? "Other" : comp.group(), g -> new java.util.ArrayList<>()).add(comp);
        }
        groups.forEach((group, members) -> {
            md.append("## ").append(sentenceCase(group)).append("\n\n");
            for (Spec.Component comp : members) section(md, comp, false, cases, shownIn, standard);
        });
        md.append("## Chat library\n\n")
                .append("The chat library reuses the standard components and draws these six itself.\n\n");
        for (Spec.Component comp : Spec.CHAT.values()) section(md, comp, true, cases, shownIn, chat);

        md.append("## Totals\n\n");
        md.append("The chat library adds ").append(chat[0]).append(" props across ").append(Spec.CHAT.size())
                .append(" components; ").append(chat[1]).append(" supported.\n\n");
        md.append(standard[0]).append(" props across ").append(Spec.STANDARD.size()).append(" components; ")
                .append(standard[1]).append(" supported.\n");
        return md.toString();
    }

    private static void section(StringBuilder md, Spec.Component comp, boolean chat, Map<String, Matrix.Case> cases,
                                Map<String, Gallery.Example> shownIn, int[] totals) {
        String key = (chat ? "chat:" : "") + comp.name();
        md.append("### ").append(heading(comp.name(), chat)).append("\n\n");
        if (!comp.description().isBlank()) md.append(comp.description().strip()).append("\n\n");
        // A slot that takes any of the content components reads as component, as in the table.
        String signature = comp.signature().replaceAll("\\((?:[A-Z]\\w* \\| ){4,}[A-Z]\\w*\\)", "component");
        md.append("`").append(signature).append("`\n\n");

        Gallery.Example example = shownIn.get(key);
        if (example == null) {
            md.append("No example yet.\n\n");
        } else if (!example.names().get(0).equals(comp.name())) {
            String owner = example.names().get(0);
            md.append("Shown in the [").append(owner).append("](#").append(anchor(heading(owner, chat)))
                    .append(") example.\n\n");
        } else {
            String img = "components/" + example.image();
            md.append("<picture>\n")
                    .append("  <source media=\"(prefers-color-scheme: dark)\" srcset=\"").append(img).append("-dark.png\">\n")
                    .append("  <img alt=\"").append(String.join(", ", example.names())).append(" example\" src=\"")
                    .append(img).append("-light.png\" width=\"600\">\n")
                    .append("</picture>\n\n")
                    .append("<details><summary>Source</summary>\n\n```openui\n").append(example.written())
                    .append("```\n\n</details>\n\n");
        }

        if (comp.props().isEmpty()) {
            md.append("No props.\n\n");
            return;
        }
        md.append("| Prop | Type | Supported | Test |\n|---|---|---|---|\n");
        for (Spec.Prop p : comp.props()) {
            String id = key + "." + p.name();
            Matrix.Case c = cases.get(id);
            totals[0]++;
            String supported = "no";
            String test = "none";
            if (c != null) {
                totals[1]++;
                supported = "✓";
                if (c.rebuilds()) supported += ", swaps the control";
                if (c.initialOnly()) supported += ", initial value";
                if (!c.rebuilds() && !c.initialOnly() && !c.note().isBlank()) supported += ", " + c.note();
                int n = c.variants().size();
                test = "`" + c.id() + "`, " + n + (n == 1 ? " value" : " values");
            }
            md.append("| `").append(p.name()).append("`").append(p.required() ? "" : " (optional)")
                    .append(" | ").append(cell(p.type())).append(" | ").append(supported)
                    .append(" | ").append(test).append(" |\n");
        }
        md.append("\n");
    }

    /** "Data Display" becomes "Data display"; "Charts (2D)" keeps its abbreviation. */
    private static String sentenceCase(String title) {
        String[] words = title.split(" ");
        for (int i = 1; i < words.length; i++) {
            if (words[i].matches("\\(?[A-Z][a-z]+\\)?")) words[i] = words[i].toLowerCase(Locale.ROOT);
        }
        return String.join(" ", words);
    }

    private static String heading(String name, boolean chat) {
        return chat ? name + " (chat library)" : name;
    }

    /** GitHub's heading anchor: lower case, spaces to hyphens, punctuation dropped. */
    private static String anchor(String heading) {
        return heading.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 -]", "").replace(' ', '-');
    }

    private static String cell(String type) {
        String flat = type.replace("|", "\\|").replace("\n", " ");
        return flat.length() > 90 ? "`" + flat.substring(0, 87) + "...`" : "`" + flat + "`";
    }
}
