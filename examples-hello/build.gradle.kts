plugins {
    application
    id("org.openjfx.javafxplugin")
}

java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }
javafx { version = "21.0.6"; modules("javafx.controls") }
application { mainClass.set("dev.openuifx.hello.HelloStream") }

dependencies {
    implementation(project(":openui-fx-components"))
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testRuntimeOnly("org.testfx:openjfx-monocle:17.0.10")
}

tasks.test {
    useJUnitPlatform()
    systemProperty("glass.platform", "Monocle")
    systemProperty("monocle.platform", "Headless")
    systemProperty("prism.order", "sw")
    systemProperty("java.awt.headless", "true")
}
