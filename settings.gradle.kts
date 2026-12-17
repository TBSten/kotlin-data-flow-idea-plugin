// Root build: the IDE plugin and the sample code it is tried against, both as included builds.
//
// - idea-plugin/ must compile with a Kotlin no newer than the one bundled in the target IDE, and one
//   Gradle build cannot mix two Kotlin Gradle Plugin versions, so it stays an independent build.
// - test-project/ is opened on its own by `runIde` and the end-to-end tests (testUi), so it is an
//   independent build as well.
//
// Run their tasks from here, e.g. `./gradlew :idea-plugin:buildPlugin` or `./gradlew :test-project:run`.

rootProject.name = "kotlin-data-flow-idea-plugin"

includeBuild("idea-plugin")
includeBuild("test-project")
