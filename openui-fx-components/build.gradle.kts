plugins {
    `java-library`
    id("org.openjfx.javafxplugin")
}
description = "JavaFX controls for the OpenUI standard library"
java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }
javafx { version = "21.0.6"; modules("javafx.controls") }
val headless = providers.gradleProperty("monocle").isPresent
dependencies {
    api(project(":openui-fx"))
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    if (headless) testRuntimeOnly("org.testfx:openjfx-monocle:17.0.10")
}
tasks.test {
    useJUnitPlatform()
    if (headless) {
        systemProperty("glass.platform", "Monocle")
        systemProperty("monocle.platform", "Headless")
        systemProperty("prism.order", "sw")
        systemProperty("java.awt.headless", "true")
    }
    addTestOutputListener { _, event ->
        if (event.message.startsWith("Markdown streaming")) logger.lifecycle(event.message.trimEnd())
    }
}
