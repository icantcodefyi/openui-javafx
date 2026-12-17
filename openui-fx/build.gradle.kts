plugins {
    `java-library`
    id("org.openjfx.javafxplugin")
}
description = "Streaming OpenUI Lang renderer for JavaFX"
java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }
javafx { version = "21.0.6"; modules("javafx.controls") }
dependencies {
    api("com.openui:openui-lang:1.3.0")
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    // Monocle 17 runs on JDK 17. The 21 artifact requires a newer JVM.
    testRuntimeOnly("org.testfx:openjfx-monocle:17.0.10")
}
tasks.test {
    useJUnitPlatform()
    inputs.dir(rootProject.file("examples/src/main/resources/dev/openuifx/examples/demos"))
    val prefixReport = rootProject.layout.buildDirectory.file("reports/prefix-streaming.json")
    outputs.file(prefixReport)
    systemProperty("prefixReport", prefixReport.get().asFile)
    addTestOutputListener { _, event ->
        if (event.message.startsWith("Prefix streaming:")) logger.lifecycle(event.message.trimEnd())
    }

    systemProperty("glass.platform", "Monocle")
    systemProperty("monocle.platform", "Headless")
    systemProperty("prism.order", "sw")
    systemProperty("java.awt.headless", "true")
}
