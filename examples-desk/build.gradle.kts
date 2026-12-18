plugins {
    application
    id("org.openjfx.javafxplugin")
}
java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }
javafx { version = "21.0.6"; modules("javafx.controls") }
application { mainClass.set("dev.openuifx.desk.Desk") }

dependencies {
    implementation(project(":openui-fx-components"))
    // For OpenAICompatibleSseClient, used only with --live.
    implementation(project(":examples"))
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

val monocle by configurations.creating
dependencies { monocle("org.testfx:openjfx-monocle:17.0.10") }
// The headless screen must be larger than the 1200x860 window.
val headlessArgs = listOf("-Dglass.platform=Monocle", "-Dmonocle.platform=Headless", "-Dheadless.geometry=1600x1200-32",
    "-Dprism.order=sw", "-Djava.awt.headless=true")

// Tests always run headless.
tasks.test {
    useJUnitPlatform()
    classpath += monocle
    jvmArgs(headlessArgs)
}

tasks.register<JavaExec>("screenshot") {
    description = "Capture the desk after the scripted answer with Monocle into docs/media/desk.png"
    group = "documentation"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("dev.openuifx.desk.Desk")
    // Desk extends Application, so JavaFX goes on the module path with Monocle patched in.
    jvmArgs("--module-path", classpath.filter { it.name.startsWith("javafx") }.asPath,
        "--add-modules", "javafx.controls", "--patch-module", "javafx.graphics=${monocle.singleFile}")
    jvmArgs(headlessArgs)
    args("--screenshot", rootProject.file("docs/media/desk.png").absolutePath)
}

// `-Pmonocle` keeps the smoke run off the desktop, as in the examples module.
if (providers.gradleProperty("monocle").isPresent) {
    tasks.named<JavaExec>("run") {
        jvmArgs(headlessArgs)
        jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("--patch-module", "javafx.graphics=${monocle.singleFile}") })
    }
}
