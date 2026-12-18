package me.tbsten.kotlindataflow.preview

import me.tbsten.kotlindataflow.graph.FlowGraph
import me.tbsten.kotlindataflow.graph.NodeKind
import me.tbsten.kotlindataflow.graph.SliceDirection
import me.tbsten.kotlindataflow.graph.SliceTreeNode
import me.tbsten.kotlindataflow.graph.SliceTreeToGraph
import me.tbsten.kotlindataflow.graph.SourceAnchor

/** Hand-made slice trees shaped like real slicer output, for the preview matrix. */
internal object SampleGraphs {

    private var nextOffset = 0
    private fun node(code: String, container: String?, kind: NodeKind, file: String, line: Int, vararg children: SliceTreeNode) =
        SliceTreeNode(code, container, kind, SourceAnchor("/sample/$file", file, offset = nextOffset++, line = line), children.toList())

    /** [node] reached through a computation: an input of its parent (to here) or the result of it (from here). */
    private fun derived(code: String, container: String?, kind: NodeKind, file: String, line: Int, vararg children: SliceTreeNode) =
        node(code, container, kind, file, line, *children).copy(derived = true)

    /** "Data flow to here" on `Text(item.name)`: from the HTTP response to the screen. */
    val toHere: FlowGraph = run {
        val json = node("response.body.json[\"name\"] as String", "toItem()", NodeKind.OPERATOR, "ItemApi.kt", 14)
        val apiName = node("name = json[\"name\"]", "toItem()", NodeKind.ARGUMENT, "ItemApi.kt", 14, json)
        val ctorParam = node("val name: String", "ItemApiResponse", NodeKind.PARAMETER, "ItemApi.kt", 6, apiName)
        val trimmed = node("dto.name.trim()", "toDomain()", NodeKind.CALL, "Item.kt", 9, ctorParam)
        val itemName = node("val name: String", "Item", NodeKind.PARAMETER, "Item.kt", 3, trimmed)
        val stable = node("item.name", "ItemDetailScreen()", NodeKind.REFERENCE, "ItemDetailScreen.kt", 21, itemName)
        node("\"name = \${item.name}\"", "ItemDetailScreen()", NodeKind.STRING_TEMPLATE, "ItemDetailScreen.kt", 21, stable)
            .let { SliceTreeToGraph.convert(it, SliceDirection.TO_HERE) }
    }

    /** "Data flow from here" on `repository.getItem()`: one value fanning out to two consumers. */
    val fromHere: FlowGraph = run {
        val text = node("Text(\"id = \${item.id}\")", "ItemDetailScreen()", NodeKind.ARGUMENT, "ItemDetailScreen.kt", 20)
        val uiState = node("uiState.value = Stable(item)", "ItemDetailViewModel.load()", NodeKind.ASSIGNMENT, "ItemDetailViewModel.kt", 12, text)
        val local = node("val item = repository.getItem()", "ItemDetailViewModel.load()", NodeKind.LOCAL_VARIABLE, "ItemDetailViewModel.kt", 11, uiState)
        val log = node("logger.log(item)", "OtherViewModel.doSomething()", NodeKind.CALL, "OtherViewModel.kt", 7)
        node("fun getItem(): Item", "ItemRepository.getItem()", NodeKind.FUNCTION, "ItemRepository.kt", 5, local, log)
            .let { SliceTreeToGraph.convert(it, SliceDirection.FROM_HERE) }
    }

    /** "Data flow to here" on `Item.id`: set from `id.toInt()`, which is computed from `ItemApiResponse.id`. */
    val derivedToHere: FlowGraph = run {
        val literal = node("\"42\"", "FakeHttpClient.get()", NodeKind.LITERAL, "ItemApi.kt", 5)
        val apiField = node("val id: String", "ItemApiResponse", NodeKind.PARAMETER, "ItemApi.kt", 11, literal)
        val toInt = node("id.toInt()", "toDomain()", NodeKind.CALL, "Item.kt", 7, derived("id", "toDomain()", NodeKind.REFERENCE, "Item.kt", 7, apiField))
        node("val id: Int", "Item", NodeKind.PARAMETER, "Item.kt", 4, toInt)
            .let { SliceTreeToGraph.convert(it, SliceDirection.TO_HERE) }
    }

    /** "Called from" on `CartViewModel.addToCart`: the click handlers of the screen, through a second view model function. */
    val calledFrom: FlowGraph = run {
        val click = node("viewModel.addToCart(1, \"Mug\")", "CartScreen.render()", NodeKind.CALL, "Cart.kt", 42)
        val twice = node("addToCart(id)", "CartViewModel.addTwice()", NodeKind.CALL, "Cart.kt", 31, node("viewModel.addTwice(2)", "CartScreen.render()", NodeKind.CALL, "Cart.kt", 43))
        node("fun addToCart(id: Int, name: String)", "CartViewModel.addToCart()", NodeKind.FUNCTION, "Cart.kt", 27, click, twice)
            .let { SliceTreeToGraph.convert(it, SliceDirection.CALLED_FROM) }
    }
}
