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

tasks.withType<JavaExec>().configureEach {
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

tasks.register<JavaExec>("tokenToFrame") {
    group = "benchmark"
    description = "Measure each streamed push through a synchronous software snapshot"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("dev.openuifx.benchmarks.FrameBenchmark")
    javaLauncher.set(javaToolchains.launcherFor(java.toolchain))
    maxHeapSize = "2g"
    if (project.hasProperty("profile")) {
        jvmArgs("-XX:StartFlightRecording=filename=build/frames.jfr,settings=profile")
    }
}

tasks.register<JavaExec>("firstInteraction") {
    systemProperty("headless.geometry", "1280x2048")
    group = "benchmark"
    description = "Replay paced demos and measure keyboard readiness and vertical movement"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("dev.openuifx.benchmarks.InteractionBenchmark")
    javaLauncher.set(javaToolchains.launcherFor(java.toolchain))
}

tasks.register<JavaExec>("coldStart") {
    group = "benchmark"
    description = "Time fresh JVMs from process start to the first software-rendered demo frame"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("dev.openuifx.benchmarks.ColdStartBenchmark")
    javaLauncher.set(javaToolchains.launcherFor(java.toolchain))
    maxHeapSize = "2g"
}

tasks.register<JavaExec>("memoryPerView") {
    group = "benchmark"
    description = "Measure retained Java heap per rendered view for each demo"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("dev.openuifx.benchmarks.MemoryBenchmark")
    javaLauncher.set(javaToolchains.launcherFor(java.toolchain))
    maxHeapSize = "2g"
}

tasks.register<JavaExec>("latency") {
    group = "benchmark"
    description = "Time to first control and per-chunk latency for each demo, and edit latency in a 20-field form"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("dev.openuifx.benchmarks.LatencyBenchmark")
    javaLauncher.set(javaToolchains.launcherFor(java.toolchain))
    maxHeapSize = "2g"
}
