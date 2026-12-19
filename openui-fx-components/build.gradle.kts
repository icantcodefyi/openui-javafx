plugins {
    `java-library`
    id("org.openjfx.javafxplugin")
}
description = "JavaFX controls for the OpenUI standard library"
java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }
javafx { version = "21.0.6"; modules("javafx.controls") }
val headless = providers.gradleProperty("monocle").isPresent
val monocleRuntime by configurations.creating
dependencies {
    api(project(":openui-fx"))
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    monocleRuntime("org.testfx:openjfx-monocle:17.0.10")
}
fun Test.useMonocle() {
    classpath += monocleRuntime
    systemProperty("glass.platform", "Monocle")
    systemProperty("monocle.platform", "Headless")
    systemProperty("prism.order", "sw")
    systemProperty("java.awt.headless", "true")
}

// Gradle gives each Test task its own XML, binary results and HTML report.
fun registerGeometryTest(name: String, monocle: Boolean) = tasks.register<Test>(name) {
    group = "verification"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform { includeTags("windowGeometry") }
    if (monocle) useMonocle()
}
registerGeometryTest("windowGeometryTest", true)
registerGeometryTest("nativeWindowGeometryTest", false)

// The timing tests read the clock, so a busy machine can fail them. They run here instead of in test.
tasks.register<Test>("timingTest") {
    group = "verification"
    description = "Tests that bound wall-clock time. Run them on an otherwise idle machine."
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform { includeTags("timing") }
    useMonocle()
    outputs.upToDateWhen { false }
}

tasks.register<Test>("quickTest") {
    group = "verification"
    description = "Node identity and streaming form tests, for quickCheck"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform { excludeTags("timing") }
    filter {
        includeTestsMatching("dev.openuifx.components.NodeIdentityTest")
        includeTestsMatching("dev.openuifx.components.forms.StreamingFormTest")
    }
    useMonocle()
    outputs.upToDateWhen { false }
}

tasks.test {
    useJUnitPlatform { excludeTags("timing") }
    // GallerySweepTest and the docs check read the canonical examples from the examples module.
    inputs.dir(rootProject.file("examples/src/main/resources/dev/openuifx/examples")).withPropertyName("galleryExamples")
    inputs.files(rootProject.file("docs/components.md")).withPropertyName("componentsDoc")
    // StreamingFidelityTest streams the conformance programs too.
    inputs.dir(rootProject.file("openui-fx/src/test/resources/conformance")).withPropertyName("conformanceFixtures")
    val updateDocs = providers.gradleProperty("openui.updateDocs").isPresent
    systemProperty("openui.updateDocs", updateDocs)
    val updateGoldens = providers.gradleProperty("updateGoldens").isPresent
    systemProperty("openui.updateGoldens", updateGoldens)
    if (updateDocs || updateGoldens) outputs.upToDateWhen { false }
    if (headless) useMonocle()
    addTestOutputListener { _, event ->
        if (event.message.startsWith("Markdown streaming")) logger.lifecycle(event.message.trimEnd())
    }
}

tasks.register<Test>("judgeTest") {
    group = "verification"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform()
    useMonocle()
    outputs.upToDateWhen { false }
}
