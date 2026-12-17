plugins {
    id("org.openjfx.javafxplugin") version "0.1.0" apply false
}
allprojects {
    group = "com.github.icantcodefyi.openui-javafx"
    version = providers.gradleProperty("releaseVersion").getOrElse("0.4.4-SNAPSHOT")
    repositories { mavenCentral() }
}

subprojects {
    tasks.withType<JavaCompile>().configureEach { options.encoding = "UTF-8" }

    plugins.withId("java-library") {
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
        }
    }
}
