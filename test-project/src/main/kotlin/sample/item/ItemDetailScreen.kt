package sample.item

/** A Compose-like "screen" without Compose: what the user finally sees. */
class ItemDetailScreen(private val viewModel: ItemDetailViewModel) {

    fun render(): String = when (val state = viewModel.uiState.value) {
        ItemDetailUiState.Loading -> "Loading…"
        is ItemDetailUiState.Stable -> {
            // Try: "Data Flow Graph: To Here" on `item` — back through the view model and the
            // repository to where the Item is built from the HTTP response.
            val item = state.item
            // A string template makes a new value, so "To Here" on `title` stops at the template.
            val title = "name = ${item.name}"
            text(title) + "\n" + text("id = ${item.id}")
        }
    }

    private fun text(value: String): String = "[Text] $value"
}
