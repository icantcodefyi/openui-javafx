package dev.openuifx.adapter;

import org.junit.jupiter.api.*;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;

import static dev.openuifx.adapter.Fixtures.*;
import static dev.openuifx.adapter.FxHarness.fx;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

class InteractionConformanceTest {
    @TestFactory Stream<DynamicTest> levelTwo() throws IOException {
        return folders().filter(p -> Files.exists(p.resolve("interactions.json")))
                .map(dir -> dynamicTest(ROOT.relativize(dir).toString(), () -> replay(dir)));
    }

    private void replay(Path dir) throws Exception {
        var test = dict(json(dir, "interactions.json"));
        var steps = rows(test.get("interactions"));
        var expected = dict(test.get("expected"));
        var app = fx(FxHarness::new);
        try {
            boolean mounted = false;
            for (var step : steps) {
                if (step.containsKey("tool")) {
                    fx(() -> { app.responses.put((String) step.get("tool"), step.get("result")); });
                    continue;
                }
                if (!mounted) {
                    fx(() -> app.load(source(dir)));
                    mounted = true;
                    app.settle();
                }
                fx(() -> {
                    if (step.get("click") instanceof String id) app.click(id);
                    else if (step.get("type") instanceof List<?> type)
                        app.type((String) type.get(0), (String) type.get(1));
                    else fail("Unrecognized interaction " + step);
                    app.view.flush();
                });
                app.settle();
            }
            if (!mounted) {
                fx(() -> app.load(source(dir)));
                app.settle();
            }
            var events = rows(expected.get("events"));
            assertEquals(events.size(), app.events.size(), app.events::toString);
            for (int i = 0; i < events.size(); i++) checkKeys(events.get(i), app.events.get(i));
            if (expected.containsKey("state")) checkKeys(dict(expected.get("state")), fx(app.view::getState));
            if (expected.containsKey("toolCalls")) assertEquals(expected.get("toolCalls"), app.calls);
        } finally {
            fx(app::close);
        }
    }
}
