package dev.openuifx.examples;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Each heading lists the components shown together in a runnable example. */
final class ComponentGalleryBuilder {
    private ComponentGalleryBuilder() {}

    static Map<String, String> snippets() {
        var entries = new LinkedHashMap<String, String>();
        try (var stream = Objects.requireNonNull(Playground.class.getResourceAsStream("gallery.openui"))) {
            String catalog = new String(stream.readAllBytes(), StandardCharsets.UTF_8)
                    .replace("SAMPLE", image("ridge")).replace("DETAIL", image("summit"));
            for (String section : catalog.strip().split("(?m)^# ")) {
                if (section.isEmpty()) continue;
                String[] parts = section.split("\n", 2);
                for (String name : parts[0].strip().split(" ")) entries.put(name, parts[1].strip());
            }
            return entries;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private static String image(String name) {
        return Objects.requireNonNull(Playground.class.getResource(name + ".png")).toExternalForm();
    }
}
