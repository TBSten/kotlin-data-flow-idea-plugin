# Kotlin Data Flow (IntelliJ plugin)

Draws the result of IntelliJ's Data Flow slicer (**Analyze Data Flow to / from Here**) for Kotlin as a
graph: where a value is born, where it is transformed, where it is only handed on, and where it ends up.
It answers the questions a reader has about code:

- *Where does this value come from / where is this field set?* — **To Here**. The graph goes on through
  calls and operators: `Item.id` is set from `id.toInt()`, which is computed from `ItemApiResponse.id`
  (dotted edges mean "is an input of a computation").
- *Where does this value go / where is it shown?* — **From Here**.
- *Where is this function called from, and finally from where in the UI?* — **Called From**: the call
  sites up to the entry points (also for a class: where it is constructed).

> Status: prototype. Targets IntelliJ IDEA / Android Studio build 253 and up (2025.3+). Verified on IntelliJ IDEA and Android Studio 253 / 261 / 262 / 263, K2 mode.

## Try it

Requirements: a JDK 25 is picked up automatically by Gradle's toolchain detection (`test-project` uses 21).

```bash
./gradlew :idea-plugin:runIde
```

This starts a sandbox IDE with the plugin and opens [`test-project/`](test-project/), a sample Kotlin
project. Put the caret on a value, then run **Data Flow Graph: To Here**, **From Here** or **Called From** from the editor's
context menu (or the *Analyze* menu). The graph appears in the **Kotlin Data Flow** tool window on the right;
click a node to select its code in the editor.
[`test-project/README.md`](test-project/README.md) lists good places to try.

The first run downloads the IDE, which takes a while.

## Develop

| Command | What it does |
|---|---|
| `./gradlew :idea-plugin:test` | Unit and light-fixture tests (K2 Analysis API, real slicer) |
| `./gradlew :idea-plugin:verifyPreview` | Headless Compose render of the graph UI, compared with the golden PNGs in `idea-plugin/snapshots/preview` |
| `./gradlew :idea-plugin:updatePreview` | Re-render the previews and refresh the goldens |
| `./gradlew :idea-plugin:testUi` | End-to-end test in a real IDE (IDE Starter + Driver). The first run downloads the IDE (~10+ min); screenshots go to `idea-plugin/build/e2e-screenshots` |
| `./gradlew :idea-plugin:buildPlugin` | Build the plugin zip |

### Supported IDE builds

The plugin is compiled once, against the oldest supported platform (2025.3 = build 253), and declares
`sinceBuild = 253` with no upper bound. `verifyPlugin` checks binary compatibility against IntelliJ IDEA and
Android Studio 253 / 261 / 262 / 263, and `test` / `testUi` were run on 253, 261 and 262. To run them against
another platform: `./gradlew :idea-plugin:test -PideVersion=2026.2.6` (also `testUi`, `runIde`).

## Layout

- `idea-plugin/` — the plugin (independent Gradle build, because it must compile with the Kotlin bundled in the target IDE).
- `test-project/` — sample code to try the plugin against (also an independent build, so the IDE can open it alone).
- Root `settings.gradle.kts` includes both, so tasks can be run from the repository root.
