plugins {
    application
    id("org.openjfx.javafxplugin") version "0.1.0"
}

val tag = providers.gradleProperty("jitpackTag").orNull
val rendererGroup = "com.github.icantcodefyi.openui-javafx"

repositories {
    exclusiveContent {
        forRepository { if (tag == null) mavenLocal() else maven("https://jitpack.io") }
        filter { includeGroup(rendererGroup) }
    }
    mavenCentral()
}

java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }
javafx { version = "21.0.6"; modules("javafx.controls") }

dependencies {
    implementation("$rendererGroup:openui-fx-components:${tag ?: "consumer-test"}")
}

application { mainClass.set("ConsumerCheck") }
