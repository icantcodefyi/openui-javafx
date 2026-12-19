package dev.openuifx.monid;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionException;

import static dev.openuifx.monid.MonidGenericToolsTest.fixture;
import static org.junit.jupiter.api.Assertions.*;

/** The model that writes OpenUI Lang through Monid, against a reply recorded from litescrape /google/gemini. */
class MonidModelTest {
    private final List<Map<String, Object>> runs = Collections.synchronizedList(new ArrayList<>());

    private MonidToolProvider provider(Double maxCost) {
        var builder = MonidToolProvider.builder("test-key");
        if (maxCost != null) builder.maxCost(maxCost);
        return builder.receiptExecutor(Runnable::run)
                .httpClient(new MonidReplay((method, path, body) -> switch (path) {
                    case "/v1/inspect" -> "/google/gemini".equals(body.get("endpoint")) ? fixture("inspect-litescrape-google-gemini.json") : null;
                    case "/v1/run" -> {
                        runs.add(body);
                        yield fixture("model-coffee-melbourne.json");
                    }
                    default -> null;
                }))
                .build();
    }

    @Test
    void theLiveSystemPromptFitsByLeavingOutExamplesAndCards() {
        String system = MonidModel.systemPrompt();
        assertTrue(system.length() > MonidModel.MAX_PROMPT, "the whole prompt is too long for one call");
        var prompt = MonidModel.prompt(system, null, "Coffee places in Melbourne with ratings");
        assertTrue(prompt.text().length() <= MonidModel.MAX_PROMPT);
        assertEquals(List.of("## Examples", "### Cards"), prompt.dropped());
        assertFalse(prompt.withPrevious());
        assertTrue(prompt.text().contains("### Forms"));
        assertTrue(prompt.text().contains("## Live Data Tools (Monid)"));
        assertTrue(prompt.text().contains("monid_run"));
        assertTrue(prompt.text().contains("## Final Verification"), "the section after Examples stays");
        assertFalse(prompt.text().contains("SnippetCardBlock("), "card signatures are left out");
        assertTrue(prompt.text().endsWith("## Request\nCoffee places in Melbourne with ratings\n\nAnswer with the openui-lang program only."));
    }

    @Test
    void aFollowUpCarriesThePreviousProgramWhenItFitsAndDropsItWhenNot() {
        String system = MonidModel.systemPrompt();
        String previous = "root = Stack([tbl])\ntbl = Table([])";
        var followUp = MonidModel.prompt(system, previous, "Add a chart");
        assertTrue(followUp.withPrevious());
        assertTrue(followUp.text().contains("## Current program"));
        assertTrue(followUp.text().contains(previous));
        assertTrue(followUp.text().length() <= MonidModel.MAX_PROMPT);

        String huge = "x = \"" + "a".repeat(40_000) + "\"";
        var without = MonidModel.prompt(system, huge, "Add a chart");
        assertFalse(without.withPrevious());
        assertFalse(without.text().contains("## Current program"));

        var tooLong = assertThrows(MonidException.class, () -> MonidModel.prompt(system, null, "a".repeat(32_000)));
        assertEquals("INVALID_ARGS", tooLong.errorCode());
    }

    @Test
    void withoutSectionStopsAtTheNextHeadingOfTheSameLevel() {
        String text = "# T\n## A\na\n### Cards\nc1\nc2\n### Forms\nf\n## Examples\ne\n## End\nz";
        assertEquals("# T\n## A\na\n### Forms\nf\n## Examples\ne\n## End\nz", MonidModel.withoutSection(text, "### Cards"));
        assertEquals("# T\n## A\na\n### Cards\nc1\nc2\n### Forms\nf\n## End\nz", MonidModel.withoutSection(text, "## Examples"));
        assertEquals(text, MonidModel.withoutSection(text, "### Missing"));
    }

    @Test
    void askRunsTheModelThroughThePriceCheckAndGivesTheProgramAndAReceipt() {
        var monid = provider(null);
        var model = new MonidModel(monid);
        var quote = model.quote().join();
        assertEquals("$0.00015 exact", quote.get("text"));
        assertEquals(true, quote.get("allowed"));
        assertTrue(runs.isEmpty(), "a quote sends nothing to the model");

        var reply = model.ask(MonidModel.systemPrompt(), null, "Coffee places in Melbourne with ratings and a chart of review counts").join();
        assertTrue(reply.text().startsWith("root = Stack("), reply.text());
        assertTrue(reply.text().contains("Query(\"monid_run\""), "the program binds live data with the same key");
        assertEquals(0.00015, reply.receipt().costUsd(), 1e-12);
        assertEquals(0.00015, reply.receipt().estimateUsd(), 1e-12);
        assertEquals("litescrape", reply.receipt().provider());
        assertEquals(1, monid.receipts().size());
        assertEquals(0.00015, monid.spentUsd(), 1e-12);

        assertEquals(1, runs.size());
        assertEquals("litescrape", runs.get(0).get("provider"));
        var input = MonidGeneric.map(runs.get(0).get("input"));
        String sent = MonidGeneric.text(MonidGeneric.map(input.get("queryParams")).get("prompt"));
        assertTrue(sent.length() <= MonidModel.MAX_PROMPT);
        assertTrue(sent.startsWith("You are an AI assistant that responds using openui-lang"));
        assertFalse(input.containsKey("body") && !MonidGeneric.map(input.get("body")).isEmpty(), "a GET endpoint takes query parameters only");
    }

    @Test
    void aCapBelowThePriceRefusesTheCallBeforeAnythingIsSent() {
        var model = new MonidModel(provider(0.0001));
        var failure = assertThrows(CompletionException.class,
                () -> model.ask(MonidModel.systemPrompt(), null, "Anything").join());
        assertInstanceOf(MonidException.class, failure.getCause());
        assertEquals("COST_LIMIT", ((MonidException) failure.getCause()).errorCode());
        assertTrue(runs.isEmpty());
    }
}
