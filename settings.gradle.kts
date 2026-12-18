plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "openui-javafx"
include("openui-fx", "openui-fx-components", "openui-fx-monid", "examples")
include("examples-hello")
include("examples-desk")
include("examples-monid")
include("examples-swing")
include("benchmarks")
// examples-hello/build.gradle.kts is the standalone getting-started project.
project(":examples-hello").buildFileName = "checkout.gradle.kts"
