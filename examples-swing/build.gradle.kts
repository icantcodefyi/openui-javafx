plugins {
    application
    id("org.openjfx.javafxplugin")
}
java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }
// javafx.swing provides JFXPanel, the Swing component that hosts a JavaFX scene.
javafx { version = "21.0.6"; modules("javafx.controls", "javafx.swing") }
application { mainClass.set("dev.openuifx.swing.TicketsApp") }

dependencies {
    implementation(project(":openui-fx-components"))
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

val monocle by configurations.creating
dependencies { monocle("org.testfx:openjfx-monocle:17.0.10") }
val headlessArgs = listOf("-Dglass.platform=Monocle", "-Dmonocle.platform=Headless", "-Dprism.order=sw",
    "-Djava.awt.headless=true")

// Tests always run headless: JavaFX on Monocle, Swing without a display.
tasks.test {
    useJUnitPlatform()
    classpath += monocle
    jvmArgs(headlessArgs)
}

// `-Pmonocle` keeps the smoke run off the desktop, as in the other examples.
if (providers.gradleProperty("monocle").isPresent) {
    tasks.named<JavaExec>("run") {
        jvmArgs(headlessArgs)
        jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("--patch-module", "javafx.graphics=${monocle.singleFile}") })
    }
}
