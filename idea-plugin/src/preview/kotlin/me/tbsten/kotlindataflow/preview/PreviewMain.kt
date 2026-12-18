@file:OptIn(InternalComposeUiApi::class) // renderComposeScene

package me.tbsten.kotlindataflow.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.renderComposeScene
import me.tbsten.kotlindataflow.graph.SliceDirection
import me.tbsten.kotlindataflow.ui.DataFlowUiState
import me.tbsten.kotlindataflow.ui.FlowGraphZoomState
import me.tbsten.kotlindataflow.ui.KotlinDataFlowToolWindowContent
import org.jetbrains.jewel.foundation.theme.JewelTheme
import org.jetbrains.jewel.intui.standalone.theme.IntUiTheme
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.system.exitProcess

/**
 * Headless preview: renders the Jewel/Compose UI to PNGs without starting an IDE, writes a
 * gallery, and syncs or compares the PNGs with the golden snapshots.
 *
 * Run through Gradle:
 * - `./gradlew updatePreview` — render all PNGs, write build/preview/index.html, and overwrite the
 *   golden (snapshots/preview) with them.
 * - `./gradlew verifyPreview` — render all PNGs and compare them with the golden; exit non-zero on
 *   any difference (changed / new / missing). The report is build/preview/report/index.html.
 *
 * Verify first; update the golden only after a human has approved the difference.
 */

/** One preview PNG per scenario and theme: the happy paths plus the empty, loading, error and narrow states. */
private data class Scenario(
    val name: String,
    val width: Int,
    val height: Int,
    val state: DataFlowUiState,
    val zoom: Float = 1f,
)

private val scenarios = listOf(
    Scenario("to-here", width = 1840, height = 300, state = DataFlowUiState.Ready(SampleGraphs.toHere)),
    Scenario("from-here", width = 900, height = 340, state = DataFlowUiState.Ready(SampleGraphs.fromHere)),
    // Zoomed out the whole graph fits and the toolbar shows the percentage; zoomed in it scrolls.
    Scenario("zoomed-out", width = 900, height = 300, state = DataFlowUiState.Ready(SampleGraphs.toHere), zoom = 0.5f),
    Scenario("zoomed-in", width = 900, height = 340, state = DataFlowUiState.Ready(SampleGraphs.fromHere), zoom = 1.5f),
    // A computation in the chain: the dotted edge says "id is an input of id.toInt()".
    Scenario("input-of", width = 1340, height = 300, state = DataFlowUiState.Ready(SampleGraphs.derivedToHere)),
    Scenario("called-from", width = 900, height = 300, state = DataFlowUiState.Ready(SampleGraphs.calledFrom)),
    Scenario("narrow-called-from", width = 360, height = 520, state = DataFlowUiState.Ready(SampleGraphs.calledFrom)),
    // A tool window docked at the side is tall and narrow: the graph flows top to bottom.
    Scenario("narrow", width = 360, height = 560, state = DataFlowUiState.Ready(SampleGraphs.fromHere)),
    Scenario("empty", width = 480, height = 120, state = DataFlowUiState.Empty),
    Scenario("loading", width = 480, height = 80, state = DataFlowUiState.Loading("repository.getItem()", SliceDirection.FROM_HERE)),
    Scenario("failed", width = 480, height = 80, state = DataFlowUiState.Failed("The slicer cannot analyze \"fun\".")),
)

private val themes = listOf("light" to false, "dark" to true)

fun main(args: Array<String>) {
    // Also passed as jvmArgs by Gradle; set here too so that running main() directly works.
    System.setProperty("java.awt.headless", "true")
    System.setProperty("skiko.renderApi", "SOFTWARE") // software rasterizer, no GPU needed

    val mode = args.firstOrNull()
    if (mode != "update" && mode != "verify") {
        System.err.println("usage: PreviewMainKt <update|verify>  (gradle: updatePreview / verifyPreview)")
        exitProcess(2)
    }

    // Relative to the working directory, which Gradle's JavaExec sets to the project directory.
    val outDir = File("build/preview")
    val goldenDir = File("snapshots/preview") // committed

    // Drop PNGs of renamed or removed scenarios before rendering.
    PreviewChecks.cleanManagedOutputs(outDir)
    outDir.mkdirs()

    val expected = scenarios.flatMap { s -> themes.map { (theme, _) -> "preview-${s.name}-$theme.png" } }.toSet()
    for (scenario in scenarios) {
        for ((theme, dark) in themes) {
            renderScenario(scenario, dark, File(outDir, "preview-${scenario.name}-$theme.png"))
        }
    }
    writeGallery(outDir, expected.sorted())

    // Machine-checked gates, so that a visual review cannot talk itself into a broken image.
    val gateFailures = buildList {
        addAll(PreviewChecks.unexpectedFileSet(outDir, expected))
        addAll(PreviewInteractionChecks.run().map { "interaction: $it" })
        addAll(
            PreviewChecks.transparentCornerPngs(expected.sorted().map { File(outDir, it) }).map {
                "transparent corner: ${it.name} — paint the render root with the theme background"
            },
        )
    }
    if (gateFailures.isNotEmpty()) {
        System.err.println("preview gates failed (${gateFailures.size}):")
        gateFailures.forEach { System.err.println("  - $it") }
        exitProcess(1)
    }

    when (mode) {
        "update" -> {
            PreviewChecks.syncGolden(outDir, goldenDir, expected)
            println("golden updated: ${goldenDir.path} (${expected.size} PNGs). Review the diff and commit it.")
            println("gallery: ${File(outDir, "index.html").path}")
        }
        "verify" -> {
            val diff = PreviewChecks.diffAgainstGolden(outDir, goldenDir, expected)
            if (diff.isEmpty()) {
                println("verifyPreview OK: matches the golden (${expected.size} PNGs)")
            } else {
                val report = writeReport(outDir, goldenDir, diff)
                System.err.println("verifyPreview failed: differs from the golden")
                diff.changed.forEach { System.err.println("  changed: $it") }
                diff.new.forEach { System.err.println("  new (not in the golden): $it") }
                diff.missing.forEach { System.err.println("  missing (only in the golden): $it") }
                System.err.println("Open ${report.path} to compare before/after. If the change is intended, run updatePreview after approval.")
                exitProcess(1)
            }
        }
    }
}

/** Standalone Jewel Int UI theme + renderComposeScene → PNG. */
private fun renderScenario(scenario: Scenario, dark: Boolean, out: File) {
    val image = renderComposeScene(width = scenario.width, height = scenario.height) {
        IntUiTheme(isDark = dark) {
            // Paint the whole root with the theme background; the transparent-corner gate relies on it.
            Box(Modifier.fillMaxSize().background(JewelTheme.globalColors.panelBackground)) {
                KotlinDataFlowToolWindowContent(scenario.state, zoomState = FlowGraphZoomState(scenario.zoom))
            }
        }
    }
    out.writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
}

/** One page showing every PNG, for review by an agent or a human. */
private fun writeGallery(outDir: File, names: List<String>) {
    val rows = names.joinToString("\n") { name ->
        """<figure><img src="$name" alt="$name"><figcaption>$name</figcaption></figure>"""
    }
    File(outDir, "index.html").writeText(
        """
        <!doctype html>
        <meta charset="utf-8">
        <title>Kotlin Data Flow preview gallery</title>
        <style>
            body { font-family: sans-serif; background: #808080; }
            figure { display: inline-block; margin: 8px; }
            img { display: block; border: 1px solid #333; image-rendering: pixelated; }
            figcaption { font-size: 12px; text-align: center; }
        </style>
        <h1>preview gallery</h1>
        $rows
        """.trimIndent(),
    )
}

/** Before/after report of a failed verify. Copies golden and actual PNGs so that it stands alone. */
private fun writeReport(outDir: File, goldenDir: File, diff: PreviewChecks.GoldenDiff): File {
    val reportDir = File(outDir, "report").apply { mkdirs() }
    File(reportDir, "golden").mkdirs()
    File(reportDir, "actual").mkdirs()

    fun copied(sub: String, dir: File, name: String): String? {
        val src = File(dir, name)
        if (!src.isFile) return null
        src.copyTo(File(reportDir, "$sub/$name"), overwrite = true)
        return "$sub/$name"
    }

    fun row(name: String, status: String): String {
        val golden = copied("golden", goldenDir, name)
        val actual = copied("actual", outDir, name)
        fun cell(path: String?) = path?.let { """<img src="$it" alt="$it">""" } ?: "<em>(none)</em>"
        return """<tr><td>$name</td><td>$status</td><td>${cell(golden)}</td><td>${cell(actual)}</td></tr>"""
    }

    val rows = diff.changed.joinToString("\n") { row(it, "changed") } + "\n" +
        diff.new.joinToString("\n") { row(it, "new") } + "\n" +
        diff.missing.joinToString("\n") { row(it, "missing") }
    val report = File(reportDir, "index.html")
    report.writeText(
        """
        <!doctype html>
        <meta charset="utf-8">
        <title>verifyPreview report</title>
        <style>
            body { font-family: sans-serif; background: #808080; }
            table { border-collapse: collapse; }
            td, th { border: 1px solid #333; padding: 6px; vertical-align: top; }
            img { display: block; max-width: 480px; image-rendering: pixelated; }
        </style>
        <h1>verifyPreview report (golden vs actual)</h1>
        <table>
            <tr><th>png</th><th>status</th><th>golden (before)</th><th>actual (after)</th></tr>
            $rows
        </table>
        """.trimIndent(),
    )
    return report
}
