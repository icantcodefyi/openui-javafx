plugins {
    `java-library`
    id("org.openjfx.javafxplugin")
}
description = "Streaming OpenUI Lang renderer for JavaFX"
java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }
javafx { version = "21.0.6"; modules("javafx.controls") }
dependencies {
    // LangInternals binds Kotlin internal members that can change in any release.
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
// Shared by the build's tests, the quick check and the timing tests. Everything runs on Monocle, with no window.
tasks.withType<Test>().configureEach {
    // The timing tests read the clock, so a busy machine can fail them. They run in timingTest instead.
    useJUnitPlatform { if (name == "timingTest") includeTags("timing") else excludeTags("timing") }
    inputs.file(rootProject.file("docs/monid.md"))
    inputs.dir(rootProject.file("examples/src/main/resources/dev/openuifx/examples/demos"))
    inputs.file(rootProject.file("tools/upstream-diff/prefixes.jsonl.gz"))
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

tasks.test {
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
}

fun registerTestTask(name: String, configure: Test.() -> Unit) = tasks.register<Test>(name) {
    group = "verification"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    // Reports from these runs go to their own folder, so they never replace the build's.
    systemProperty("streamReports", layout.buildDirectory.dir("reports/$name").get().asFile)
    systemProperty("prefixReport", layout.buildDirectory.file("reports/$name/prefix-streaming.json").get().asFile)
    // Always run, so the summary lines print.
    outputs.upToDateWhen { false }
    configure()
}

registerTestTask("quickTest") {
    description = "Conformance, a sample of the upstream diff, and streaming and identity tests, for quickCheck"
    filter {
        for (test in listOf("ProgramConformanceTest", "InteractionConformanceTest", "UpstreamDiffTest", "StreamingTest",
                "StreamingTortureTest", "StreamingPoliciesTest", "TypingDuringStreamingTest", "EmbeddingTest"))
            includeTestsMatching("dev.openuifx.adapter.$test")
    }
    systemProperty("upstreamDiff.every", "8")
}

registerTestTask("timingTest") {
    description = "Tests that bound wall-clock time. Run them on an otherwise idle machine."
}

registerTestTask("judgeTest") {
    doFirst {
        // A failed test must never inherit evidence from a previous run.
        layout.buildDirectory.dir("reports/judgeTest").get().asFile.deleteRecursively()
    }
}

// Gradle writes a plain version for strictly(), which Maven treats as a preference.
publishing.publications.named<MavenPublication>("mavenJava") {
    pom.withXml {
        val dependencies = asElement().getElementsByTagName("dependency")
        for (i in 0 until dependencies.length) {
            val dependency = dependencies.item(i) as org.w3c.dom.Element
            if (dependency.getElementsByTagName("groupId").item(0).textContent == "com.openui" &&
                dependency.getElementsByTagName("artifactId").item(0).textContent == "openui-lang") {
                val version = dependency.getElementsByTagName("version").item(0)
                version.textContent = "[${version.textContent}]"
            }
        }
    }
}
