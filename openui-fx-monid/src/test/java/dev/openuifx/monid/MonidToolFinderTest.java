package dev.openuifx.monid;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Finding endpoints for a request live, against replies recorded from the real Monid API. */
class MonidToolFinderTest {
    private final List<String> seen = Collections.synchronizedList(new ArrayList<>());

    private MonidToolProvider monid(boolean discoverWorks) {
        return MonidToolProvider.builder("test-key").receiptExecutor(Runnable::run)
                .httpClient(new MonidReplay((method, path, body) -> {
                    seen.add(method + " " + path + " " + MonidGeneric.text(body.get("provider")) + " " + MonidGeneric.text(body.get("endpoint")));
                    return switch (path) {
                        case "/v1/discover" -> {
                            assertEquals(true, body.get("readonly"));
                            yield discoverWorks ? MonidGenericToolsTest.fixture("discover-google-maps-reviews.json") : null;
                        }
                        case "/v1/inspect" -> switch (MonidGeneric.text(body.get("endpoint"))) {
                            case "/google/maps-reviews" -> MonidGenericToolsTest.fixture("inspect-crawl4ai-maps-reviews.json");
                            case "/google/maps-places" -> MonidGenericToolsTest.fixture("inspect-crawl4ai-maps-places.json");
                            case "/send-messages" -> MonidGenericToolsTest.fixture("inspect-agentmail-send-messages.json");
                            default -> null;
                        };
                        default -> null;
                    };
                })).build();
    }

    @Test
    void findsEndpointsWithDiscoverAndPricesThemWithInspect() {
        var found = new MonidToolFinder(monid(true)).find("  google maps reviews ").join();
        assertFalse(found.fallback());
        assertEquals("google maps reviews", found.question());
        assertTrue(seen.get(0).startsWith("POST /v1/discover"), seen.toString());
        // Only the best few are read, and only those that could be read are offered.
        long inspected = seen.stream().filter(s -> s.startsWith("POST /v1/inspect")).count();
        assertEquals(MonidToolFinder.MAX_TOOLS, inspected);
        assertEquals(List.of("crawl4ai /google/maps-reviews"), found.tools().stream().map(MonidToolFinder.Tool::label).toList());
        var tool = found.tools().get(0);
        assertEquals("$0.00014 per call", tool.price());
        assertFalse(tool.shortList());

        String section = found.promptSection();
        assertTrue(section.startsWith("Monid's search found these endpoints for this request."), section);
        assertTrue(section.contains("`crawl4ai` `/google/maps-reviews`"), section);
        assertTrue(section.contains("Price now: $0.00014 per call"), section);
        assertTrue(section.contains("place: string required"), section);
        assertTrue(section.contains("sort: string \"relevant\"|\"newest\""), section);
        assertEquals("crawl4ai /google/maps-reviews $0.00014 per call", found.summary());
    }

    @Test
    void fallsBackToTheShortListWhenDiscoverFails() {
        var found = new MonidToolFinder(monid(false)).find("coffee in Sydney").join();
        assertTrue(found.fallback());
        assertTrue(found.reason().contains("Monid found nothing for discover"), found.reason());
        // Only the short-list endpoints this replay can inspect are offered, each with its live price.
        assertEquals(List.of("crawl4ai /google/maps-places"), found.tools().stream().map(MonidToolFinder.Tool::label).toList());
        assertTrue(found.tools().get(0).shortList());
        String section = found.promptSection();
        assertTrue(section.startsWith("Monid's search could not be used for this request"), section);
        assertTrue(section.contains("Example input `{query: \"coffee\", location: \"Sydney NSW\", limit: 8}`"), section);
    }

    @Test
    void endpointsTheBudgetCannotPayForAreLeftOut() {
        var poor = MonidToolProvider.builder("test-key").sessionBudget(0.0001).receiptExecutor(Runnable::run)
                .httpClient(new MonidReplay((method, path, body) -> switch (path) {
                    case "/v1/discover" -> MonidGenericToolsTest.fixture("discover-google-maps-reviews.json");
                    case "/v1/inspect" -> MonidGenericToolsTest.fixture("inspect-crawl4ai-maps-reviews.json");
                    default -> null;
                })).build();
        var found = new MonidToolFinder(poor).find("google maps reviews").join();
        assertTrue(found.tools().isEmpty(), found.toString());
        assertTrue(found.promptSection().startsWith("No endpoints could be found"));
    }

    @Test
    void theSnippetNamesNoPricesAndTakesTheEndpointsGiven() {
        String standard = MonidToolProvider.systemPromptSnippet();
        assertTrue(standard.contains(MonidToolFinder.shortList()));
        assertFalse(standard.matches("(?s).*\\$0\\.\\d+ per call.*"), "prices change, so the prompt states none");
        String found = MonidToolProvider.systemPromptSnippet("- `x` `/y`: found now.");
        assertTrue(found.contains("- `x` `/y`: found now."));
        assertFalse(found.contains(MonidToolFinder.shortList()));
    }
}
