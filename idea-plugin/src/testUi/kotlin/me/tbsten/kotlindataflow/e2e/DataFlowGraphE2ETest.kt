package me.tbsten.kotlindataflow.e2e

import com.intellij.driver.client.Driver
import com.intellij.driver.client.Remote
import com.intellij.driver.client.service
import com.intellij.driver.sdk.invokeAction
import com.intellij.driver.sdk.openFile
import com.intellij.driver.sdk.singleProject
import com.intellij.driver.sdk.ui.components.common.codeEditor
import com.intellij.driver.sdk.ui.components.common.ideFrame
import com.intellij.driver.sdk.waitFor
import com.intellij.driver.sdk.waitForIndicators
import com.intellij.ide.starter.driver.engine.runIdeWithDriver
import com.intellij.ide.starter.models.IdeInfo
import com.intellij.ide.starter.models.TestCase
import com.intellij.ide.starter.plugins.PluginConfigurator
import com.intellij.ide.starter.project.LocalProjectInfo
import com.intellij.ide.starter.runner.Starter
import com.intellij.tools.ide.starter.product.idea.ultimate.IdeaUltimate
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Reads the plugin's project service inside the running IDE. */
@Remote("me.tbsten.kotlindataflow.service.DataFlowGraphService", plugin = "me.tbsten.kotlin-data-flow")
interface DataFlowGraphServiceRef {
    fun debugSummary(): String

    /** The zoom as the tool window's toolbar shows it, e.g. "110%". */
    fun zoomPercent(): String
}

/**
 * End to end in a real IDE: open ../test-project, put the caret on a value, run the
 * "Data Flow Graph: To Here" action from the editor and check that the tool window got a graph.
 * Screenshots go to build/e2e-screenshots.
 */
class DataFlowGraphE2ETest {

    @Test
    fun `data flow graph to here shows the path from the repository to the screen`() {
        val projectDir = copyOutsideRepository(
            Path.of(checkNotNull(System.getProperty("e2e.test.project")) { "e2e.test.project is set by the testUi task" }),
        )
        val screenshots = Path.of(checkNotNull(System.getProperty("e2e.screenshots"))).createDirectories()

        Starter.newContext(
            testName = "dataFlowGraphToHere",
            testCase = TestCase(IdeInfo.IdeaUltimate, projectInfo = LocalProjectInfo(projectDir))
                .withVersion(checkNotNull(System.getProperty("ide.test.version"))),
        ).apply {
            PluginConfigurator(this).installPluginFromPath(Path.of(checkNotNull(System.getProperty("path.to.build.plugin"))))
        }.runIdeWithDriver().useDriverAndCloseIde {
            // Gradle import and indexing of test-project.
            waitForIndicators(10.minutes)
            openFile("src/main/kotlin/sample/item/ItemDetailScreen.kt")

            ideFrame {
                codeEditor {
                    // The caret on `item` in `val item = state.item`.
                    moveCaretToText("item = state.item")
                    invokeAction("KotlinDataFlow.ToHere", component = component)
                }
            }

            val summary = waitFor(
                message = "the Data Flow Graph tool window gets a graph",
                timeout = 2.minutes,
                interval = 1.seconds,
                getter = { graphService().debugSummary() },
                checker = { it.startsWith("Ready") || it.startsWith("Failed") },
            )
            takeScreenshot(screenshots.resolve("to-here-ItemDetailScreen-item.png").toString())
            println("E2E graph: $summary")

            assertTrue(summary.startsWith("Ready direction=TO_HERE"), summary)
            // The path reaches back through the view model and the repository to the domain mapping.
            assertTrue(summary.contains("getItem"), summary)
            assertTrue(summary.contains("toDomain"), summary)
            // Declarations are labelled by their code, not by the comment in front of them.
            assertTrue(!summary.contains("// Try"), summary)
            assertTrue(summary.contains("SOURCE"), summary)

            // The zoom actions (the toolbar's + / − / Fit as IDE actions) move the zoom the tool window shows.
            assertTrue(graphService().zoomPercent() == "100%", graphService().zoomPercent())
            ideFrame {
                codeEditor {
                    invokeAction("KotlinDataFlow.ZoomIn", component = component)
                    waitFor(message = "zoom in to 110%", timeout = 20.seconds, getter = { graphService().zoomPercent() }, checker = { it == "110%" })
                    invokeAction("KotlinDataFlow.ZoomOut", component = component)
                    invokeAction("KotlinDataFlow.ZoomOut", component = component)
                    invokeAction("KotlinDataFlow.ZoomOut", component = component)
                    waitFor(message = "zoom out to 75%", timeout = 20.seconds, getter = { graphService().zoomPercent() }, checker = { it == "75%" })
                    // Let the tool window repaint at the new size before the screenshot.
                    Thread.sleep(1_000)
                }
            }
            takeScreenshot(screenshots.resolve("to-here-ItemDetailScreen-item-zoomed-out.png").toString())
        }
    }

    /**
     * Opens a copy, not ../test-project itself: inside this git repository the IDE asks in a modal
     * dialog whether to add its own files to git, and the dialog stalls the Gradle sync. The copy also
     * keeps .idea / build output out of the repository.
     */
    private fun copyOutsideRepository(source: Path): Path {
        val target = Files.createTempDirectory("kotlin-data-flow-e2e-")
        val skipped = setOf("build", ".gradle", ".idea", ".kotlin")
        source.toFile().walkTopDown()
            .onEnter { it == source.toFile() || it.name !in skipped }
            .filter { it.isFile }
            .forEach { file ->
                val dest = target.resolve(source.relativize(file.toPath()).toString())
                dest.parent.createDirectories()
                Files.copy(file.toPath(), dest)
                if (file.canExecute()) dest.toFile().setExecutable(true)
            }
        return target
    }

    private fun Driver.graphService(): DataFlowGraphServiceRef = service<DataFlowGraphServiceRef>(singleProject())
}
