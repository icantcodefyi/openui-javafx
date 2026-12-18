plugins {
    `java-library`
    id("org.openjfx.javafxplugin")
}
description = "Monid tool provider for OpenUI/FX"
java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }
javafx { version = "21.0.6"; modules("javafx.controls") }
val monocleRuntime by configurations.creating
dependencies {
    api(project(":openui-fx"))
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    monocleRuntime("org.testfx:openjfx-monocle:17.0.10")
}
tasks.test {
    useJUnitPlatform()
    // The panel tests start JavaFX; Monocle keeps them off the desktop.
    classpath += monocleRuntime
    systemProperty("glass.platform", "Monocle")
    systemProperty("monocle.platform", "Headless")
    systemProperty("prism.order", "sw")
    systemProperty("java.awt.headless", "true")
}
