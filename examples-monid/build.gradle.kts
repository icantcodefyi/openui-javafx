plugins {
    application
    id("org.openjfx.javafxplugin")
}
java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }
javafx { version = "21.0.6"; modules("javafx.controls") }
application { mainClass.set("dev.openuifx.answers.AnswerDesk") }

dependencies {
    implementation(project(":openui-fx-components"))
    implementation(project(":openui-fx-monid"))
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

val monocle by configurations.creating
dependencies { monocle("org.testfx:openjfx-monocle:17.0.10") }
// The headless screen must be larger than the 1240x860 window.
val headlessArgs = listOf("-Dglass.platform=Monocle", "-Dmonocle.platform=Headless", "-Dheadless.geometry=1600x1200-32",
    "-Dprism.order=sw", "-Djava.awt.headless=true")
// AnswerDesk extends Application, so JavaFX goes on the module path with Monocle patched in.
fun JavaExec.headless() {
    jvmArgs("--module-path", classpath.filter { it.name.startsWith("javafx") }.asPath,
        "--add-modules", "javafx.controls", "--patch-module", "javafx.graphics=${monocle.singleFile}")
    jvmArgs(headlessArgs)
}

// Tests always run headless and never touch the network.
tasks.test {
    useJUnitPlatform()
    classpath += monocle
    jvmArgs(headlessArgs)
}

tasks.register<JavaExec>("screenshot") {
    description = "Replay the first recorded answer with Monocle and save docs/media/answer-desk.png"
    group = "documentation"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("dev.openuifx.answers.AnswerDesk")
    headless()
    args("--replay", "--screenshot", rootProject.file("docs/media/answer-desk.png").absolutePath)
}

tasks.register<JavaExec>("recordAnswers") {
    description = "Ask the recorded questions live with MONID_API_KEY, headless, and save each answer's Monid traffic"
    group = "documentation"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("dev.openuifx.answers.AnswerDesk")
    headless()
    args("--record", file("src/main/resources/dev/openuifx/answers/recorded").absolutePath)
    providers.gradleProperty("questions").orNull?.let { args(it) }
}

// `-Pmonocle` keeps the run and the smoke check off the desktop.
if (providers.gradleProperty("monocle").isPresent) {
    tasks.named<JavaExec>("run") {
        jvmArgs(headlessArgs)
        jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("--patch-module", "javafx.graphics=${monocle.singleFile}") })
    }
}
