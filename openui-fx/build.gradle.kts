plugins {
    `java-library`
    id("org.openjfx.javafxplugin")
}
description = "Streaming OpenUI Lang renderer for JavaFX"
java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }
javafx { version = "21.0.6"; modules("javafx.controls") }
dependencies {
    // LangInternals reads members that are internal to this exact release, so the version is pinned.
    api("com.openui:openui-lang") { version { strictly("1.3.0") } }
    testImplementation(project(":openui-fx-components"))
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    // Monocle 17 runs on JDK 17. The 21 artifact requires a newer JVM.
    testRuntimeOnly("org.testfx:openjfx-monocle:17.0.10")
}
tasks.javadoc {
    // The reference covers the host and component APIs. The adapter package is internal.
    exclude("dev/openuifx/adapter/**")
    // Every public type and member in the reference needs a comment.
    with(options as StandardJavadocDocletOptions) {
        addBooleanOption("Xdoclint:all,-missing", false)
        addBooleanOption("Xdoclint:all", true)
    }
}
tasks.test {
    useJUnitPlatform()
    inputs.file(rootProject.file("docs/monid.md"))
    inputs.dir(rootProject.file("examples/src/main/resources/dev/openuifx/examples/demos"))
    inputs.file(rootProject.file("tools/upstream-diff/prefixes.jsonl.gz"))
    val reports = rootProject.layout.buildDirectory.dir("reports")
    systemProperty("streamReports", reports.get().asFile)
    // Long fuzz runs: -Pfuzz.iterations=N, -Pfuzz.minutes=M, -Pfuzz.seed=S (see docs/streaming-report.md).
    for (name in listOf("fuzz.iterations", "fuzz.minutes", "fuzz.seed", "fuzz.stallMs", "fuzz.shrinkBudget", "fuzz.only", "fuzz.trace"))
        providers.gradleProperty(name).orNull?.let { systemProperty(name, it) }
    // A long fuzz run outgrows the default test heap.
    if (providers.gradleProperty("fuzz.minutes").isPresent || providers.gradleProperty("fuzz.iterations").isPresent) maxHeapSize = "2g"
    for (name in listOf("prefix-production", "typing-during-streaming", "upstream-diff", "fuzz"))
        outputs.file(reports.map { it.file("$name.json") })
    val prefixReport = reports.map { it.file("prefix-streaming.json") }
    outputs.file(prefixReport)
    systemProperty("prefixReport", prefixReport.get().asFile)
    // Say how many upstream fixtures passed, so a conformance run prints its result.
    val levels = mapOf("dev.openuifx.adapter.ProgramConformanceTest" to "Level 1 fixtures",
        "dev.openuifx.adapter.InteractionConformanceTest" to "Level 2 fixtures")
    afterSuite(KotlinClosure2<TestDescriptor, TestResult, Unit>({ suite, result ->
        val level = levels[suite.name]
        if (level != null && suite.className == suite.name)
            logger.lifecycle("$level: ${result.successfulTestCount} of ${result.testCount} passed")
    }))
    addTestOutputListener { _, event ->
        if (event.message.startsWith("Prefix streaming:") || event.message.contains("states compared with upstream") ||
            event.message.startsWith("Production prefixes") || event.message.startsWith("Typing during streaming") ||
            event.message.startsWith("Fuzz")) {
            logger.lifecycle(event.message.trimEnd())
        }
    }

    systemProperty("glass.platform", "Monocle")
    systemProperty("monocle.platform", "Headless")
    systemProperty("prism.order", "sw")
    systemProperty("java.awt.headless", "true")
}
