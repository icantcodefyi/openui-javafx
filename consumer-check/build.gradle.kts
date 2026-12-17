plugins {
    application
    id("org.openjfx.javafxplugin") version "0.1.0"
}

repositories {
    mavenLocal { content { includeGroup("com.github.icantcodefyi.openui-javafx") } }
    mavenCentral()
}

java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }
javafx { version = "21.0.6"; modules("javafx.controls") }

dependencies {
    implementation("com.github.icantcodefyi.openui-javafx:openui-fx-components:consumer-test")
}

application { mainClass.set("ConsumerCheck") }
