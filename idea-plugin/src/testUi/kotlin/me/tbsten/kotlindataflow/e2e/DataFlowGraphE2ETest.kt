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
import com.intellij.ide.starter.models.TestCase
import com.intellij.ide.starter.plugins.PluginConfigurator
import com.intellij.ide.starter.project.LocalProjectInfo
import com.intellij.ide.starter.runner.Starter
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Reads the plugin's project service inside the running IDE. */
@Remote("me.tbsten.kotlindataflow.service.DataFlowGraphService", plugin = "me.tbsten.kotlin-data-flow")
interface DataFlowGraphServiceRef {
    fun debugSummary(): String

    /** The zoom as the tool window's toolbar shows it, e.g. "110%". */
    fun zoomPercent(): String
    fun debugFinishedRuns(): Int
    fun debugClickNode(codePart: String): Boolean
    fun debugSelectedText(): String
}

/**
 * End to end in a real IDE: open ../test-project and, for each question a user would ask, put the
 * caret on the place, run the action from the editor and check what the tool window got. The
 * questions are the use cases the graph is for: where does this value come from / go to, where is
 * this function called from. Screenshots go to build/e2e-screenshots.
 *
 * One IDE session runs all of them (starting an IDE is the expensive part); failures are collected
 * and reported together.
 */
class DataFlowGraphE2ETest {

    private class Scenario(
        val name: String,
        val file: String,
        /** The caret goes on the first occurrence of this text. */
        val caretOn: String,
        val action: String,
        /** Each must be a substring of the summary the service reports. */
        val expects: List<String>,
        /** Click the node whose code contains the first, and expect the editor to select exactly the second. */
        val clickNode: Pair<String, String>? = null,
    )

    private val scenarios = listOf(
        Scenario(
            "item-to-here",
            "src/main/kotlin/sample/item/ItemDetailScreen.kt",
            "item = state.item",
            "KotlinDataFlow.ToHere",
            // Through the view model and the repository to the domain mapping, and on to the response.
            listOf("Ready direction=TO_HERE", "getItem", "toDomain", "SOURCE"),
        ),
        Scenario(
            "domain-id-to-here",
            "src/main/kotlin/sample/item/Item.kt",
            "id: Int",
            "KotlinDataFlow.ToHere",
            // The field is set from id.toInt(), which is computed from ItemApiResponse.id.
            listOf("Ready direction=TO_HERE", "id.toInt()", "val id: String", "~>id.toInt()"),
            clickNode = "id.toInt()" to "id.toInt()",
        ),
        Scenario(
            "api-id-from-here",
            "src/main/kotlin/sample/item/ItemApi.kt",
            "id: String",
            "KotlinDataFlow.FromHere",
            // ItemApiResponse.id flows on into Item.id through toInt() and is shown on the screen.
            listOf("Ready direction=FROM_HERE", "id.toInt()", "val id: Int", "~>id.toInt()"),
        ),
        Scenario(
            "cart-quantity-to-here",
            "src/main/kotlin/sample/ui/Cart.kt",
            "quantity: Int",
            "KotlinDataFlow.ToHere",
            // Set by the default value and by copy() in increase().
            listOf("Ready direction=TO_HERE", "item.quantity + 1"),
        ),
        Scenario(
            "viewmodel-function-called-from",
            "src/main/kotlin/sample/ui/Cart.kt",
            "fun addToCart",
            "KotlinDataFlow.CalledFrom",
            // From the click handler of the screen.
            listOf("Ready direction=CALLED_FROM", "viewModel.addToCart(1, \"  Mug \")", "SOURCE"),
            clickNode = "viewModel.addToCart" to "viewModel.addToCart(1, \"  Mug \")",
        ),
        Scenario(
            "repository-function-called-from",
            "src/main/kotlin/sample/ui/Cart.kt",
            "fun add(item",
            "KotlinDataFlow.CalledFrom",
            // Two steps up: the view model, then the screen.
            listOf("Ready direction=CALLED_FROM", "repository.add(", "viewModel.addToCart(1", "viewModel.increase("),
        ),
        Scenario(
            "implementation-called-from",
            "src/main/kotlin/sample/ui/Cart.kt",
            "override fun add(item",
            "KotlinDataFlow.CalledFrom",
            // The view model calls it through the CartRepository interface: still the same chain up to the screen.
            listOf("Ready direction=CALLED_FROM", "repository.add(", "viewModel.addToCart(1", "viewModel.increase("),
        ),
        Scenario(
            "data-class-called-from",
            "src/main/kotlin/sample/ui/Cart.kt",
            "class CartItem",
            "KotlinDataFlow.CalledFrom",
            // Where the data class is built.
            listOf("Ready direction=CALLED_FROM", "CartItem(id = id, name = name.trim())"),
        ),
    )

    private val moreScenarios = listOf(
        Scenario(
            "total-label-to-here",
            "src/main/kotlin/sample/pricing/PriceCalculator.kt",
            "yen = total",
            "KotlinDataFlow.ToHere",
            // Prices, quantities, coupon and membership merge through arithmetic.
            listOf("Ready direction=TO_HERE", "subtotal(cart)", "discount(cart, isMember)", "SOURCE"),
        ),
        Scenario(
            "shout-from-here",
            "src/main/kotlin/sample/lambda/Lambdas.kt",
            "text: String): String = text.let",
            "KotlinDataFlow.FromHere",
            listOf("Ready direction=FROM_HERE", "uppercase()"),
        ),
        Scenario(
            "call-site-called-from",
            "src/main/kotlin/sample/ui/Cart.kt",
            "addToCart(1,",
            "KotlinDataFlow.CalledFrom",
            // The caret on a call: who calls the function that is called here.
            listOf("Ready direction=CALLED_FROM", "fun addToCart", "SOURCE"),
        ),
        Scenario(
            "caret-in-comment-to-here",
            "src/main/kotlin/sample/item/ItemDetailScreen.kt",
            "A Compose-like",
            "KotlinDataFlow.ToHere",
            // Nothing to analyze: a clear message, not an exception or a half graph.
            listOf("Failed:", "the element at the caret"),
        ),
    )

    @Test
    fun `the graph answers where a value comes from, where it goes and who calls a function`() {
        val projectDir = copyOutsideRepository(
            Path.of(checkNotNull(System.getProperty("e2e.test.project")) { "e2e.test.project is set by the testUi task" }),
        )
        val screenshots = Path.of(checkNotNull(System.getProperty("e2e.screenshots"))).createDirectories()

        Starter.newContext(
            testName = "dataFlowGraphTour",
            testCase = TestCase(ideaUltimate(), projectInfo = LocalProjectInfo(projectDir))
                .withVersion(checkNotNull(System.getProperty("ide.test.version"))),
        ).apply {
            PluginConfigurator(this).installPluginFromPath(Path.of(checkNotNull(System.getProperty("path.to.build.plugin"))))
        }.runIdeWithDriver().useDriverAndCloseIde {
            // Gradle import and indexing of test-project.
            waitForIndicators(10.minutes)

            val failures = mutableListOf<String>()
            for (scenario in scenarios + moreScenarios) {
                runCatching { run(scenario, screenshots) }
                    .onFailure { failures += "${scenario.name}: ${it.message}" }
            }
            // The zoom actions (the toolbar's + / − / Fit as IDE actions) move the zoom the tool window shows.
            runCatching {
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
            }.onFailure { failures += "zoom: ${it.message}" }

            assertTrue(failures.isEmpty(), failures.joinToString("\n"))
        }
    }

    private fun Driver.run(scenario: Scenario, screenshots: Path) {
        openFile(scenario.file)
        val before = graphService().debugFinishedRuns()
        ideFrame {
            codeEditor {
                moveCaretToText(scenario.caretOn)
                invokeAction(scenario.action, component = component)
            }
        }
        waitFor(
            message = "${scenario.name}: the tool window gets a graph",
            timeout = 2.minutes,
            interval = 1.seconds,
            getter = { graphService().debugFinishedRuns() },
            checker = { it > before },
        )
        val summary = graphService().debugSummary()
        println("E2E ${scenario.name}: $summary")
        scenario.clickNode?.let { (codePart, selected) ->
            assertTrue(graphService().debugClickNode(codePart), "${scenario.name}: no node contains $codePart")
            val text = waitFor(
                message = "${scenario.name}: the node's code is selected in the editor",
                timeout = 20.seconds,
                interval = 500.milliseconds,
                getter = { graphService().debugSelectedText() },
                checker = { it.isNotEmpty() },
            )
            assertTrue(text == selected, "${scenario.name}: selected `$text`, expected `$selected`")
        }
        // Let the editor and the tool window repaint after the click before the picture is taken.
        Thread.sleep(1500)
        takeScreenshot(screenshots.resolve("${scenario.name}.png").toString())
        val missing = scenario.expects.filterNot { summary.contains(it) }
        assertTrue(missing.isEmpty(), "missing $missing in: $summary")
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
