import javax.inject.Inject

plugins {
    id("org.openjfx.javafxplugin") version "0.1.0" apply false
}

/**
 * JavaFX loads {@code name.bss} in place of {@code name.css} when both are on the classpath.
 * Shipping JavaFX's own binary form saves parsing the stylesheet text in the first scene.
 */
abstract class BinaryStylesheets @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val stylesheets: ConfigurableFileCollection
    @get:Classpath abstract val javafx: ConfigurableFileCollection
    @get:OutputDirectory abstract val output: DirectoryProperty

    @TaskAction fun compile() {
        stylesheets.asFileTree.visit {
            if (isDirectory) return@visit
            val target = output.file(relativePath.pathString.removeSuffix(".css") + ".bss").get().asFile
            target.parentFile.mkdirs()
            exec.javaexec {
                classpath = javafx
                mainClass.set("com.sun.javafx.css.parser.Css2Bin")
                args(file.absolutePath, target.absolutePath)
            }
        }
    }
}
tasks.register("quickCheck") {
    group = "verification"
    description = "Conformance, a sample of the upstream diff, streaming and identity tests and the smoke run, all headless"
    dependsOn(":openui-fx:quickTest", ":openui-fx-components:quickTest", ":examples:quickTest", ":examples:smoke")
}
tasks.register("componentContactSheet") {
    group = "documentation"
    description = "Render all 82 standard components to PNG tiles and light/dark contact sheets under build/reports/components"
    dependsOn(":examples:componentContactSheet")
}

// JitPack serves Git tags under its own group. Maven Central releases pass -Pcentral.
val central = providers.gradleProperty("central").isPresent

allprojects {
    group = if (central) "io.github.icantcodefyi" else "com.github.icantcodefyi.openui-javafx"
    version = providers.gradleProperty("releaseVersion").getOrElse("0.7.0-SNAPSHOT")
    repositories {
        // Google's copy of Maven Central. CI runners share IPs, and Central answers them with 429s.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
    }
}

subprojects {
    tasks.withType<JavaCompile>().configureEach { options.encoding = "UTF-8" }

    plugins.withId("java-library") {
        val binaryCss = tasks.register<BinaryStylesheets>("binaryStylesheets") {
            description = "Compile the stylesheets to the binary form JavaFX prefers"
            stylesheets.from(fileTree("src/main/resources") { include("**/*.css") })
            javafx.from(configurations.named("runtimeClasspath").map { it.filter { jar -> jar.name.startsWith("javafx-") } })
            output.set(layout.buildDirectory.dir("generated/binary-css"))
        }
        extensions.configure<SourceSetContainer> { named("main") { resources.srcDir(binaryCss) } }
        apply(plugin = "maven-publish")
        extensions.configure<JavaPluginExtension> {
            withSourcesJar()
            withJavadocJar()
        }
        tasks.withType<Javadoc>().configureEach {
            options.encoding = "UTF-8"
            // Javadoc warnings fail the build. Modules can widen the lint, as openui-fx does.
            (options as StandardJavadocDocletOptions).addBooleanOption("Xdoclint:all,-missing", true)
            (options as StandardJavadocDocletOptions).addBooleanOption("Werror", true)
        }
        extensions.configure<PublishingExtension> {
            publications.create<MavenPublication>("mavenJava") {
                from(components["java"])
                pom {
                    val repo = "https://github.com/icantcodefyi/openui-javafx"
                    name.set(project.name)
                    description.set(provider { project.description })
                    url.set(repo)
                    licenses {
                        license {
                            name.set("MIT License")
                            url.set("$repo/blob/main/LICENSE")
                        }
                    }
                    developers {
                        developer {
                            id.set("icantcodefyi")
                            name.set("icantcodefyi")
                            url.set("https://github.com/icantcodefyi")
                        }
                    }
                    scm {
                        connection.set("scm:git:$repo.git")
                        developerConnection.set("scm:git:ssh://git@github.com/icantcodefyi/openui-javafx.git")
                        url.set(repo)
                    }
                }
            }
            // .github/workflows/central.yml zips this folder and uploads it to Maven Central.
            repositories.maven {
                name = "staging"
                url = uri(rootProject.layout.buildDirectory.dir("central-staging"))
            }
        }
        // Only the release workflow has the key. Local -Pcentral builds stay unsigned.
        if (central && System.getenv("SIGNING_KEY") != null) {
            apply(plugin = "signing")
            extensions.configure<SigningExtension> {
                useInMemoryPgpKeys(System.getenv("SIGNING_KEY"), System.getenv("SIGNING_PASSWORD"))
                sign(extensions.getByType<PublishingExtension>().publications)
            }
        }
    }
}

apply(from = "gradle/judge.gradle.kts")
apply(from = "gradle/docs-site.gradle.kts")
