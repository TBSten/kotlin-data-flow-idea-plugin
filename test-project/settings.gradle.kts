// test-project is its own build so that it can be opened alone in the IDE (runIde, the testUi
// end-to-end tests) without importing the plugin build. The root build pulls it in with includeBuild.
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

rootProject.name = "test-project"
