// The build of the IDE plugin (IntelliJ IDEA / Android Studio, build 253 and up).
// Versions live in gradle/libs.versions.toml.
import org.jetbrains.intellij.platform.gradle.IntelliJPlatformType
import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.intellij.platform.gradle.models.ProductRelease
import org.jetbrains.intellij.platform.gradle.tasks.VerifyPluginTask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

plugins {
    alias(libs.plugins.kotlin.jvm)
    // Same version as Kotlin.
    alias(libs.plugins.kotlin.compose.compiler)
    // Only for the standalone Compose Desktop of the headless preview.
    alias(libs.plugins.compose.multiplatform)
    // No version here: it is set in settings.gradle.kts, and setting it twice collides.
    id("org.jetbrains.intellij.platform")
    // Marks the copy that syncPreviewSources writes (below) as generated in the IDE.
    idea
}

group = "me.tbsten.kotlindataflow"   // CUSTOMIZE
version = "0.1.0"              // CUSTOMIZE

// JBR 25, which the 261, 262 and 263 platforms run on (standalone Jewel for 263 is Java 25 bytecode too).
// The plugin itself is compiled to Java 21 bytecode below, because 253 runs on JBR 21.
// Gradle picks an installed JDK 25 by itself (toolchain auto-detection).
kotlin {
    jvmToolchain(25)
    compilerOptions {
        // The IDEs this plugin runs in bundle Kotlin 2.2 to 2.4 (253: 2.2.20, 261: 2.3.10, 262: 2.4.0, 263: 2.4.10) and provide the
        // stdlib at runtime, so do not use language features or stdlib API newer than that even though
        // the compiler is newer (see `kotlin` in gradle/libs.versions.toml).
        languageVersion.set(KotlinVersion.KOTLIN_2_2)
        apiVersion.set(KotlinVersion.KOTLIN_2_2)
    }
}
// The plugin, its unit tests and the preview are Java 21 bytecode: 253 runs the unit tests (and the
// plugin) on JBR 21, which rejects newer class files. 261+ run on JBR 25, which runs 21 just as well.
// Only the end-to-end tests (src/testUi) stay on 25: the Driver of 263 has Java 25 inline functions.
// There are no Java sources, but the JVM-target check wants compileJava to agree.
// Every source set but testUi (matched by name, since `preview` is created further down).
tasks.withType<KotlinJvmCompile>().configureEach {
    if (name != "compileTestUiKotlin") compilerOptions.jvmTarget.set(JvmTarget.JVM_21)
}
tasks.withType<JavaCompile>().configureEach {
    if (name != "compileTestUiJava") options.release.set(21)
}

// The UI Composables in src/shared/kotlin are compiled twice: into the plugin against the IDE's
// bundled Jewel, and into `preview` against standalone Jewel, so the headless PNGs show what ships.
// Only `main` reads the directory as it is. IntelliJ puts a directory in one module only: listing
// src/shared/kotlin under `preview` too leaves the preview module without it, and the preview's
// references to the shared code unresolved in the IDE (the build still passes). So `preview`
// compiles a copy that a sync task writes under build/generated, shown as generated sources.
val syncPreviewSources = tasks.register<Sync>("syncPreviewSources") {
    description = "Copies src/shared/kotlin for the `preview` source set to compile."
    from("src/shared/kotlin")
    into(layout.buildDirectory.dir("generated/sources/preview/kotlin"))
}
sourceSets {
    main { kotlin.srcDir("src/shared/kotlin") }
    // srcDir(task) also makes the preview's compilation depend on the copy.
    create("preview") { kotlin.srcDir(syncPreviewSources) }
}
idea.module.generatedSourceDirs.add(layout.buildDirectory.dir("generated/sources/preview/kotlin").get().asFile)
val previewImplementation: Configuration = configurations.getByName("previewImplementation")

// The platform to compile and test against. The default (libs.versions.intellijIdea) is the oldest
// supported one; try another with e.g. `./gradlew test -PideVersion=2026.3.1`.
val ideVersion = providers.gradleProperty("ideVersion").orElse(libs.versions.intellijIdea).get()
// IDE Starter (testUi) changed at 262: IdeProductProvider.IU became IdeInfo.IdeaUltimate (in a
// separate product module), and JUnit 5 stopped coming in transitively. See src/testUi*/.
val legacyStarter = ideVersion.startsWith("2025.") || ideVersion.startsWith("2026.1")
sourceSets.named("testUi") {
    kotlin.srcDir(if (legacyStarter) "src/testUiStarter261/kotlin" else "src/testUiStarter262/kotlin")
}

dependencies {
    intellijPlatform {
        // Build against the oldest supported platform (2025.3 = build 253) so the compiler rejects APIs
        // newer than it; newer builds are covered by verifyPlugin. intellijIdeaCommunity(...) no longer
        // resolves from 253 on.
        intellijIdea(ideVersion)
        // Brings the Analysis API (K2), so analyze { } works without further dependencies.
        bundledPlugin("org.jetbrains.kotlin")
        // Jewel, Compose and Skiko come from the IDE rather than from the plugin. Each line pairs
        // with a <module name="..."/> in plugin.xml.
        bundledModule("intellij.platform.jewel.foundation")
        bundledModule("intellij.platform.jewel.ui")
        bundledModule("intellij.platform.jewel.ideLafBridge")
        bundledModule("intellij.libraries.compose.runtime.desktop")
        // Named explicitly because it does not put runtime on the compile classpath by itself.
        bundledModule("intellij.libraries.compose.foundation.desktop")
        bundledModule("intellij.libraries.skiko")
        // BasePlatformTestCase and friends.
        testFramework(TestFrameworkType.Platform)
    }
    // The platform no longer supplies JUnit 4, which BasePlatformTestCase is based on.
    testImplementation(libs.junit4)
    // The pure-JVM preview gates (PreviewChecks) are tested from `test`. Standalone Compose is
    // deliberately not put on the test classpath, where it would clash with the bundled one.
    // Side effect: the shared UI classes are on the test classpath twice (from main and from
    // preview). Harmless while tests do not load them.
    testImplementation(sourceSets["preview"].output)

    // renderComposeScene lives in ui; Compose publishes one artifact with the Skiko binaries of
    // every desktop OS (compose.desktop.currentOs is deprecated).
    val composeVersion = libs.versions.composeMultiplatform.get()
    previewImplementation("org.jetbrains.compose.ui:ui:$composeVersion")
    previewImplementation("org.jetbrains.compose.foundation:foundation:$composeVersion")
    // The Compose Compiler plugin applies to every source set and refuses to compile without a
    // Compose runtime; the end-to-end tests (src/testUi) use none, so give them one at compile time only.
    "testUiCompileOnly"("org.jetbrains.compose.runtime:runtime:$composeVersion")
    // Starter pulls in the JUnit Vintage engine, which refuses to start without JUnit 4.12+.
    "testUiRuntimeOnly"(libs.junit4)
    if (legacyStarter) {
        "testUiImplementation"("org.junit.jupiter:junit-jupiter:5.11.4")
        "testUiRuntimeOnly"("org.junit.platform:junit-platform-launcher")
    }
    val jewelForIde = libs.versions.jewelForIde.get()
    previewImplementation("org.jetbrains.jewel:jewel-int-ui-standalone:${libs.versions.jewel.get()}-$jewelForIde")
    // Without it AllIconsKeys render as magenta placeholders in the standalone preview.
    previewImplementation("com.jetbrains.intellij.platform:icons:$jewelForIde")
}

intellijPlatform {
    // A small plugin: skip starting a headless IDE to index settings.
    buildSearchableOptions = false
    pluginConfiguration {
        ideaVersion {
            sinceBuild = "253"
            // No upper bound: every future build is declared compatible. That promise is only
            // safe with `./gradlew verifyPlugin` (configured below) running on CI; otherwise
            // narrow it to "261.*".
            untilBuild = provider { null }
        }
    }
    // `./gradlew verifyPlugin` checks binary compatibility against the IDEs recommended for the
    // since/until range above. It downloads those IDEs, so run it on CI rather than every build.
    pluginVerification {
        ides {
            recommended()
            // The Android Studio releases in the range (the IDEs this plugin is mainly used in).
            select {
                types = listOf(IntelliJPlatformType.AndroidStudio)
                channels = listOf(ProductRelease.Channel.RELEASE)
                sinceBuild = "253"
            }
        }
        // The slicer classes (SliceNode, SliceRootNode, ...) are @ApiStatus.Internal in 262+, and this
        // plugin is built on them on purpose (it draws what the slicer finds). Keep that from failing
        // the build; binary incompatibilities and broken plugin structure still fail it.
        failureLevel = listOf(
            VerifyPluginTask.FailureLevel.COMPATIBILITY_PROBLEMS,
            VerifyPluginTask.FailureLevel.INVALID_PLUGIN,
            VerifyPluginTask.FailureLevel.MISSING_DEPENDENCIES,
        )
    }
}

// K2 for the Analysis API in tests, paired with <supportsKotlinPluginMode supportsK2="true"/>.
// No useJUnitPlatform(): BasePlatformTestCase is JUnit 4 based.
tasks.test { systemProperty("idea.kotlin.plugin.use.k2", "true") }

// updatePreview / verifyPreview: run the preview main() on the standalone classpath.
// The first argument picks the mode; the working directory is this project directory.
fun registerPreviewTask(name: String, mode: String, desc: String) = tasks.register<JavaExec>(name) {
    group = "preview"
    description = desc
    mainClass.set("me.tbsten.kotlindataflow.preview.PreviewMainKt")
    classpath = sourceSets["preview"].runtimeClasspath
    jvmArgs("-Djava.awt.headless=true", "-Dskiko.renderApi=SOFTWARE")
    args(mode)
}
registerPreviewTask("updatePreview", "update", "Render preview PNGs, write the gallery, and force-refresh the golden snapshots.")
registerPreviewTask("verifyPreview", "verify", "Render preview PNGs and fail the build if any differs from the golden snapshots (VRT gate).")

// Open the sample project (../test-project) in the sandbox IDE.
tasks.runIde {
    argumentProviders += CommandLineArgumentProvider { listOf(rootDir.resolveSibling("test-project").absolutePath) }
}

// End-to-end tests in a real IDE (IDE Starter + Driver), from src/testUi: `./gradlew testUi`.
// The task (IntelliJ Platform Gradle Plugin 2.20+) installs the plugin zip into a downloaded IDE of
// the target version and is not part of `check`; it opens ../test-project and saves screenshots.
tasks.named<Test>("testUi") {
    systemProperty("e2e.test.project", rootDir.resolveSibling("test-project").absolutePath)
    systemProperty("e2e.screenshots", layout.buildDirectory.dir("e2e-screenshots").get().asFile.absolutePath)
}
