plugins {
    application
    id("org.openjfx.javafxplugin")
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(17))
    }
}

javafx {
    version = "21.0.6"
    modules("javafx.controls")
}

dependencies {
    implementation(project(":openui-fx-components"))
    // Headless Monocle so `./gradlew :benchmarks:run` works without opening a window.
    runtimeOnly("org.testfx:openjfx-monocle:17.0.10")
}

application {
    mainClass.set("dev.openuifx.benchmarks.StreamingBenchmark")
}

tasks.named<JavaExec>("run") {
    jvmArgs(
        "--add-exports=javafx.graphics/com.sun.glass.ui=ALL-UNNAMED",
        "--add-exports=javafx.graphics/com.sun.glass.events=ALL-UNNAMED",
        "--add-exports=javafx.graphics/com.sun.glass.utils=ALL-UNNAMED",
        "--add-exports=javafx.graphics/com.sun.javafx.application=ALL-UNNAMED",
        "--add-exports=javafx.graphics/com.sun.javafx.iio=ALL-UNNAMED",
        "--add-exports=javafx.graphics/com.sun.javafx.tk=ALL-UNNAMED",
        "--add-exports=javafx.graphics/com.sun.javafx.util=ALL-UNNAMED",
        "--add-exports=javafx.graphics/com.sun.prism=ALL-UNNAMED",
        "--add-exports=javafx.graphics/com.sun.prism.sw=ALL-UNNAMED",
        "--add-exports=javafx.base/com.sun.javafx.logging=ALL-UNNAMED"
    )
    systemProperty("glass.platform", "Monocle")
    systemProperty("monocle.platform", "Headless")
    systemProperty("prism.order", "sw")
    systemProperty("java.awt.headless", "true")
    systemProperty(
        "benchmarks.demosDir",
        rootProject.file("examples/src/main/resources/dev/openuifx/examples/demos").absolutePath
    )
}
