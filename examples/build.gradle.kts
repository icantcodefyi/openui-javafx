plugins {
    application
    id("org.openjfx.javafxplugin")
}
java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }
javafx { version = "21.0.6"; modules("javafx.controls") }
dependencies { implementation(project(":openui-fx-components")) }
application { mainClass.set("dev.openuifx.examples.Playground") }
