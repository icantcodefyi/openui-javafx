plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "openui-javafx"
include("openui-fx", "openui-fx-components", "openui-fx-monid", "examples")
include("examples-hello")
include("benchmarks")
