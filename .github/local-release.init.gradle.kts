// Lets CI run the standalone getting-started project against this checkout.
// Run ./gradlew publishToMavenLocal -PreleaseVersion=consumer-test first.
val rendererGroup = "com.github.icantcodefyi.openui-javafx"

allprojects {
    repositories {
        exclusiveContent {
            forRepository { mavenLocal() }
            filter { includeGroup(rendererGroup) }
        }
    }
    configurations.configureEach {
        resolutionStrategy.eachDependency {
            if (requested.group == rendererGroup) useVersion("consumer-test")
        }
    }
}
