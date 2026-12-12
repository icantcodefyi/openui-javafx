plugins {
    application
    id("org.openjfx.javafxplugin")
}
java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }
javafx { version = "21.0.6"; modules("javafx.controls") }
dependencies {
    implementation(project(":openui-fx-components"))
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
tasks.test { useJUnitPlatform() }
application { mainClass.set("dev.openuifx.examples.Playground") }

tasks.register<JavaExec>("screenshots") {
    description = "Render every bundled demo off-screen into docs/*.png"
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
    args(rootProject.file("docs").absolutePath)
}
