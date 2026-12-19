plugins {
    application
    id("org.openjfx.javafxplugin")
}
java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }
javafx { version = "21.0.6"; modules("javafx.controls") }
dependencies {
    implementation(project(":openui-fx-components"))
    implementation(project(":openui-fx-monid"))
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
val headless = providers.gradleProperty("monocle").isPresent
val headlessArgs = listOf("-Dglass.platform=Monocle", "-Dmonocle.platform=Headless", "-Dprism.order=sw", "-Djava.awt.headless=true")
tasks.test {
    useJUnitPlatform()
    // DocSnippetsTest compares code blocks in the guides with the files they show.
    systemProperty("repoRoot", rootProject.projectDir.absolutePath)
    inputs.files(fileTree(rootProject.file("docs")) { include("*.md") })
    inputs.file(rootProject.file("README.md")).withPropertyName("readme")
    inputs.dir(rootProject.file("examples-hello")).withPropertyName("helloProject")
    inputs.dir(rootProject.file("examples-desk/src")).withPropertyName("deskSources")
    inputs.file(rootProject.file("examples-desk/README.md")).withPropertyName("deskReadme")
    inputs.dir(rootProject.file("examples-swing/src")).withPropertyName("swingSources")
    inputs.file(rootProject.file("examples-swing/README.md")).withPropertyName("swingReadme")
    // JBangDemoTest checks the script against the demos and the release the README names.
    inputs.dir(rootProject.file("examples-monid/src/main")).withPropertyName("answerDeskSources")
    inputs.dir(rootProject.file("jbang")).withPropertyName("jbangScript")
    inputs.file(rootProject.file("jbang-catalog.json")).withPropertyName("jbangCatalog")
}
application { mainClass.set("dev.openuifx.examples.Playground") }

tasks.register<JavaExec>("screenshots") {
    description = "Render every bundled demo off-screen into docs/media/*.png"
    group = "documentation"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("dev.openuifx.examples.Screenshots")
    jvmArgs = buildList {
        add("--module-path")
        add(classpath.filter { it.name.startsWith("javafx") }.asPath)
        add("--add-modules")
        add("javafx.controls")
        add("-Djava.awt.headless=true")
        System.getProperty("sheet.width")?.let { add("-Dsheet.width=$it") }
        System.getProperty("sheet.height")?.let { add("-Dsheet.height=$it") }
    }
    args(rootProject.file("docs/media").absolutePath)
}

tasks.register<JavaExec>("video") {
    dependsOn("hero")
    description = "Render the Playground demo, README loop and poster with FFmpeg"
    group = "documentation"
    val suites = listOf(project(":openui-fx"), project(":openui-fx-components"), project(":openui-fx-monid"), project, project(":examples-hello"))
    dependsOn(suites.map { "${it.path}:test" })
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("dev.openuifx.examples.VideoRenderer")
    jvmArgs("--module-path", classpath.filter { it.name.startsWith("javafx") }.asPath,
        "--add-modules", "javafx.controls", "-Djava.awt.headless=true")
    args(rootProject.file("docs/media").absolutePath)
    args(suites.map { it.layout.buildDirectory.dir("test-results/test").get().asFile.absolutePath })
}

val monocle by configurations.creating
dependencies { monocle("org.testfx:openjfx-monocle:17.0.10") }

tasks.register<JavaExec>("hero") {
    description = "Render the README flight booking loop with Monocle and FFmpeg"
    group = "documentation"
    classpath = sourceSets["main"].runtimeClasspath + monocle
    mainClass.set("dev.openuifx.examples.HeroRenderer")
    jvmArgs("-Dglass.platform=Monocle", "-Dmonocle.platform=Headless", "-Dprism.order=sw", "-Djava.awt.headless=true")
    args(rootProject.file("docs/media/hero.gif").absolutePath)
}

tasks.register<JavaExec>("playgroundScreenshots") {
    description = "Capture the finished flight booking replay in both themes with Monocle"
    group = "documentation"
    classpath = sourceSets["main"].runtimeClasspath + monocle
    mainClass.set("dev.openuifx.examples.Screenshots")
    jvmArgs("-Dglass.platform=Monocle", "-Dmonocle.platform=Headless", "-Dprism.order=sw", "-Djava.awt.headless=true")
    args(rootProject.file("docs/media").absolutePath, "--playground")
}

tasks.register<JavaExec>("componentGallery") {
    description = "Render every component's example in both themes into docs/components with Monocle"
    group = "documentation"
    classpath = sourceSets["main"].runtimeClasspath + monocle
    mainClass.set("dev.openuifx.examples.ComponentGalleryRenderer")
    jvmArgs("-Dglass.platform=Monocle", "-Dmonocle.platform=Headless", "-Dprism.order=sw", "-Djava.awt.headless=true")
    val out = rootProject.file("docs/components")
    args(out.absolutePath)
    doLast {
        // Lossless recompression when oxipng is installed; the PNGs are valid either way.
        val oxipng = listOf("/opt/homebrew/bin/oxipng", "/usr/local/bin/oxipng", "/usr/bin/oxipng").map(::File).firstOrNull { it.canExecute() }
        if (oxipng == null) {
            logger.lifecycle("oxipng not found; images are not recompressed")
        } else {
            val pngs = out.listFiles { f -> f.name.endsWith(".png") }!!.sortedBy { it.name }.map { it.absolutePath }
            providers.exec { commandLine(listOf(oxipng.absolutePath, "-o", "4", "--strip", "safe", "-q") + pngs) }.result.get()
        }
        val bytes = out.listFiles { f -> f.name.endsWith(".png") }!!.sumOf { it.length() }
        logger.lifecycle("docs/components: %.1f MB".format(bytes / 1_048_576.0))
    }
}

tasks.register<JavaExec>("componentContactSheet") {
    description = "Render all 82 standard components to PNG tiles and light/dark contact sheets under build/reports/components with Monocle"
    group = "documentation"
    classpath = sourceSets["main"].runtimeClasspath + monocle
    mainClass.set("dev.openuifx.examples.ComponentContactSheetRenderer")
    jvmArgs("-Dglass.platform=Monocle", "-Dmonocle.platform=Headless", "-Dprism.order=sw", "-Djava.awt.headless=true")
    val out = rootProject.layout.buildDirectory.dir("reports/components").get().asFile
    args(out.absolutePath)
    doLast {
        val oxipng = listOf("/opt/homebrew/bin/oxipng", "/usr/local/bin/oxipng", "/usr/bin/oxipng").map(::File).firstOrNull { it.canExecute() }
        if (oxipng != null) {
            val sheets = listOf("components-light.png", "components-dark.png")
                .map { File(out, it) }.filter { it.exists() }.map { it.absolutePath }
            if (sheets.isNotEmpty()) {
                providers.exec { commandLine(listOf(oxipng.absolutePath, "-o", "4", "--strip", "safe", "-q") + sheets) }.result.get()
            }
        }
    }
}

tasks.register<Test>("quickTest") {
    group = "verification"
    description = "The README quick start, the guide snippets and the rating example, for quickCheck"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath + monocle
    useJUnitPlatform()
    filter {
        for (test in listOf("QuickStartTest", "DocSnippetsTest", "rating.RatingComponentTest"))
            includeTestsMatching("dev.openuifx.examples.$test")
    }
    systemProperty("repoRoot", rootProject.projectDir.absolutePath)
    jvmArgs(headlessArgs)
    outputs.upToDateWhen { false }
}

tasks.register<JavaExec>("smoke") {
    group = "verification"
    description = "Replay a Playground demo headless and print SMOKE OK"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("dev.openuifx.examples.Playground")
    // Playground extends Application, so JavaFX goes on the module path with Monocle patched in.
    jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOf("--module-path", classpath.filter { it.name.startsWith("javafx") }.asPath, "--add-modules", "javafx.controls",
            "--patch-module", "javafx.graphics=${monocle.singleFile}")
    })
    jvmArgs(headlessArgs)
    args("--smoke")
    // In quickCheck, the smoke run goes last, after the tests have printed their results.
    mustRunAfter("quickTest", ":openui-fx:quickTest", ":openui-fx-components:quickTest")
}

// `-Pmonocle` (or `monocle=true` in ~/.gradle/gradle.properties) keeps tests and the smoke run off the desktop.
if (headless) {
    tasks.test { classpath += monocle; jvmArgs(headlessArgs) }
    tasks.named<JavaExec>("run") {
        jvmArgs(headlessArgs)
        // The app runs on the module path, so Monocle is patched into javafx.graphics.
        jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("--patch-module", "javafx.graphics=${monocle.singleFile}") })
    }
}

tasks.register<Test>("judgeTest") {
    group = "verification"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath + monocle
    useJUnitPlatform()
    jvmArgs(headlessArgs)
    outputs.upToDateWhen { false }
}
