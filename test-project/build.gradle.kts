// Sample Kotlin code to open in the sandbox IDE (`./gradlew :idea-plugin:runIde`) and try the
// plugin against. Not a dependency of the plugin. See README.md for where to put the caret.
plugins {
    kotlin("jvm") version "2.5.0"
    application
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
}

application { mainClass = "sample.MainKt" }
