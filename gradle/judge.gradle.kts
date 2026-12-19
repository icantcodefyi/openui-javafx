import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.io.ByteArrayOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import kotlin.math.roundToLong

// One selection drives both the headless test tasks and the commands in the report.
data class Check(val label: String, val module: String, val className: String,
                 val evidence: String? = null, val method: String? = null) {
    val test = if (method == null) className else "$className.$method"
}

fun core(label: String, test: String, evidence: String? = null, method: String? = null) =
    Check(label, "openui-fx", "dev.openuifx.adapter.$test", evidence, method)
fun components(label: String, test: String) =
    Check(label, "openui-fx-components", "dev.openuifx.components.$test")

val checks = listOf(
    core("Level 1 fixtures", "ProgramConformanceTest"),
    core("Level 2 fixtures", "InteractionConformanceTest"),
    core("TypeScript differential", "UpstreamDiffTest", "upstream-diff"),
    core("§2.3 @Count", "LanguageRulesTest", method = "countOmitsUnresolvedReferences"),
    core("§3.5 nested @Each", "LanguageRulesTest", method = "nestedEachShadowsOuterElement"),
    core("§6.1 query default", "RuntimeTest", method = "reactiveQueryWaitsForFinishAndDiscardsStaleResults"),
    core("§6.1 dependent queries", "DependentQueryTest"),
    core("Production prefixes and identity", "ProductionPrefixTest", "prefix-production"),
    core("Typing and selection", "TypingDuringStreamingTest", "typing-during-streaming"),
    components("Standard registry", "StandardComponentsCoverageTest"),
    core("Chat registry and interactions", "ChatLibraryTest"),
    components("Standard and chat samples", "StandardComponentsRenderTest"),
    components("Component prop matrix", "matrix.ComponentPropMatrixTest"),
    components("Golden layouts, light and dark", "golden.ComponentGoldenSnapshotTest"),
    Check("Recorded model replay", "examples", "dev.openuifx.examples.RecordedModelStreamTest"),
    core("Bounded streaming fuzz", "StreamingFuzzTest", "fuzz"),
    core("Fuzz regressions", "StreamingFuzzRegressionTest")
)

fun Element.has(tag: String) = getElementsByTagName(tag).length > 0

fun Element.tests(method: String?): List<Element> {
    val cases = getElementsByTagName("testcase")
    return (0 until cases.length).map { cases.item(it) as Element }
        .filter { method == null || it.getAttribute("name") == "$method()" }
}

fun clauseCounts(diff: Map<*, *>): Map<String, Int> =
    (diff["divergences"] as? List<*>).orEmpty().groupingBy {
        (it as? Map<*, *>)?.get("clause") as? String ?: "unmapped"
    }.eachCount()

val modules = checks.groupBy { it.module }
modules.forEach { (module, selected) ->
    project(":$module").tasks.withType<Test>().configureEach {
        if (name == "judgeTest") selected.forEach { filter.includeTestsMatching(it.test) }
    }
}

val output = layout.buildDirectory.dir("reports/judge")
val smokeOutput = ByteArrayOutputStream()
var smokeStart = 0L
var smokeMs = 0L

// Let every suite finish, then fail the aggregate after writing both formats.
// Standalone smoke and test invocations retain Gradle's normal failure handling.
gradle.taskGraph.whenReady {
    if (hasTask(":judgeCheck")) {
        allTasks.filterIsInstance<Test>().filter { it.name == "judgeTest" }.forEach { it.ignoreFailures = true }
        allTasks.filterIsInstance<JavaExec>().firstOrNull { it.path == ":examples:smoke" }?.apply {
            isIgnoreExitValue = true
            standardOutput = smokeOutput
            doFirst { smokeStart = System.nanoTime() }
            doLast {
                smokeMs = (System.nanoTime() - smokeStart) / 1_000_000
                logger.lifecycle(smokeOutput.toString("UTF-8").trimEnd())
            }
        }
    }
}

tasks.register("judgeCheck") {
    group = "verification"
    description = "Run the full renderer evidence headlessly and write build/reports/judge/report.{json,md}"
    dependsOn(modules.keys.map { ":$it:judgeTest" }, ":examples:smoke")
    outputs.dir(output)
    outputs.upToDateWhen { false }

    doLast {
        val dir = output.get().asFile.apply { mkdirs() }
        val xml = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        val evidence = mutableMapOf<String, Map<*, *>>()
        val results = checks.map { check ->
            val task = project(":${check.module}").tasks.named<Test>("judgeTest").get()
            val file = task.reports.junitXml.outputLocation.file("TEST-${check.className}.xml").get().asFile
            val suite = if (task.state.didWork && file.isFile) xml.parse(file).documentElement else null
            val tests = suite?.tests(check.method).orEmpty()
            val failures = tests.filter { it.has("failure") || it.has("error") }
            val skipped = tests.count { it.has("skipped") }
            val total = tests.size
            val timing = if (check.method == null) suite else tests.singleOrNull()
            val seconds = timing?.getAttribute("time")?.toDoubleOrNull() ?: 0.0
            if (check.className.endsWith(".StreamingFuzzRegressionTest")) {
                evidence["regressions"] = tests.associate { it.getAttribute("name") to
                    (it !in failures && !it.has("skipped")) }
            }
            val details = check.evidence
            if (details != null && suite != null) {
                val json = task.project.layout.buildDirectory.file("reports/judgeTest/$details.json").get().asFile
                if (json.isFile) evidence[details] = JsonSlurper().parse(json, "UTF-8") as Map<*, *>
            }
            val problem = when {
                total == 0 -> "No tests ran"
                failures.isNotEmpty() -> "Failed ${failures.first().getAttribute("name")}"
                skipped > 0 -> "$skipped skipped"
                details != null && details !in evidence -> "Missing $details.json"
                details == "upstream-diff" && clauseCounts(evidence.getValue(details)) !=
                    mapOf("§2.3" to 1721, "§4 rule 7" to 330) -> "Unmapped or missing divergence"
                else -> null
            }
            mapOf("name" to check.label, "passed" to (problem == null), "problem" to problem,
                "total" to total, "failed" to failures.size,
                "failedTests" to failures.map { it.getAttribute("name") },
                "skipped" to skipped, "successful" to total - failures.size - skipped,
                "durationMs" to (seconds * 1000).roundToLong(),
                "command" to "./gradlew -Pmonocle :${check.module}:test --rerun --tests '${check.test}'")
        }.toMutableList()
        val smoke = project(":examples").tasks.named<JavaExec>("smoke").get()
        val smokeOk = smoke.state.didWork && smoke.executionResult.get().exitValue == 0 &&
            "SMOKE OK" in smokeOutput.toString("UTF-8").lines()
        results.add(mapOf("name" to "Playground smoke", "passed" to smokeOk, "total" to 1,
            "successful" to if (smokeOk) 1 else 0, "failed" to if (smokeOk) 0 else 1, "skipped" to 0,
            "durationMs" to smokeMs, "command" to "./gradlew -Pmonocle :examples:run --args=--smoke"))
        val passed = results.count { it["passed"] == true }
        val summary = "$passed of ${results.size} checks passed"
        val report = mapOf("passed" to (passed == results.size), "checks" to results, "evidence" to evidence)
        dir.resolve("report.json").writeText(JsonOutput.prettyPrint(JsonOutput.toJson(report)) + "\n")
        dir.resolve("report.md").writeText(buildString {
            appendLine("# Renderer verification\n")
            appendLine("**$summary** with Monocle.\n")
            appendLine("| Check | Result | Passed / run | Time (ms) | Reproduce |")
            appendLine("| --- | --- | ---: | ---: | --- |")
            for (row in results) {
                val status = if (row["passed"] == true) "PASS" else "FAIL (${row["problem"] ?: "smoke"})"
                appendLine("| ${row["name"]} | $status | ${row["successful"]} / ${row["total"]} | ${row["durationMs"]} | `${row["command"]}` |")
            }
            appendLine()
            evidence["upstream-diff"]?.let {
                val groups = clauseCounts(it)
                appendLine("${it["equal"]} of ${it["compared"]} frames matched TypeScript across ${it["programs"]} programs. " +
                    "See [report.json](report.json) for ${it["differences"]} differences (${groups.entries.joinToString { e -> "${e.key} × ${e.value}" }}).\n")
            }
            evidence["prefix-production"]?.let {
                appendLine("${it["compared"]} production prefixes, ${it["identities"]} identity checks and ${it["finished"]} finished views.\n")
            }
            evidence["typing-during-streaming"]?.let {
                appendLine("${it["keyEvents"]} key events across ${it["rendersWhileTyping"]} renders, ${it["withSelection"]} with selected text.\n")
            }
            evidence["fuzz"]?.let {
                appendLine("## Streaming fuzz\n")
                appendLine("${it["iterations"]} cases, ${it["events"]} user events, ${it["flushes"]} flushes and ${it["failures"]} distinct failures.")
                appendLine("The limit is ${it["stallMsAfterFirstFlush"]} ms per flush after the first and ${it["caseTimeoutSeconds"]} s per case.\n")
                val seeds = it["seeds"] as List<*>
                appendLine("Seeds ${seeds.firstOrNull()} through ${seeds.lastOrNull()} ran in order.\n")
                appendLine("The runner checks ${(it["invariants"] as List<*>).joinToString()}.\n")
            }
            evidence["regressions"]?.let {
                appendLine("${it.values.count { passed -> passed == true }} of ${it.size} saved traces passed. See [report.json](report.json) for each result.")
            }
        })
        logger.lifecycle("$summary. See $dir/report.md and $dir/report.json")
        if (passed != results.size) throw GradleException(summary)
    }
}
