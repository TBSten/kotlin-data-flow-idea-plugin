// Root build: the sample code (test-project) plus the IDE plugin as an included build.
//
// idea-plugin/ is an independent build (its own settings.gradle.kts / version catalog) because an
// IntelliJ plugin must be compiled with a Kotlin no newer than the one bundled in the target IDE,
// and one Gradle build cannot mix two Kotlin Gradle Plugin versions. includeBuild keeps it isolated
// while still letting the root run its tasks, e.g. `./gradlew :idea-plugin:buildPlugin`.

pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}

rootProject.name = "kotlin-data-flow-idea-plugin"

include(":test-project")
includeBuild("idea-plugin")
