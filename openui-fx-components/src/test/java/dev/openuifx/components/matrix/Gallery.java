package dev.openuifx.components.matrix;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The canonical example for every component: the same snippets the playground gallery and
 * docs/components.md images use, read from the examples module. Bundled images become an
 * inline PNG so the components module needs nothing from the examples classpath.
 */
final class Gallery {
    private Gallery() {}

    /**
     * One example; {@code names} lists the components it shows and the first names its image.
     * {@code written} is the snippet as the file has it, with SAMPLE and DETAIL image names.
     */
    record Example(List<String> names, String source, String written, boolean chat) {
        String id() { return (chat ? "chat:" : "") + String.join(" ", names); }
        String image() { return (chat ? "chat-" : "") + names.get(0); }
    }

    static final Path DIR = Path.of(System.getProperty("openui.examplesDir",
            "../examples/src/main/resources/dev/openuifx/examples"));

    static List<Example> examples() {
        List<Example> out = new ArrayList<>(read("gallery.openui", false));
        out.addAll(read("chat-gallery.openui", true));
        return out;
    }

    private static List<Example> read(String file, boolean chat) {
        try {
            String catalog = Files.readString(DIR.resolve(file));
            List<Example> out = new ArrayList<>();
            for (String section : catalog.strip().split("(?m)^# ")) {
                if (section.isEmpty()) continue;
                String[] parts = section.split("\n", 2);
                String written = parts[1].strip() + "\n";
                String source = written.replace("SAMPLE", Checks.PNG).replace("DETAIL", Checks.PNG);
                out.add(new Example(List.of(parts[0].strip().split(" ")), source, written, chat));
            }
            return out;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
