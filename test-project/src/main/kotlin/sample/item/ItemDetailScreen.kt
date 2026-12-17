package sample.item

/** A Compose-like "screen" without Compose: what the user finally sees. */
class ItemDetailScreen(private val viewModel: ItemDetailViewModel) {

    fun render(): String = when (val state = viewModel.uiState.value) {
        ItemDetailUiState.Loading -> "Loading…"
        is ItemDetailUiState.Stable -> {
            val item = state.item
            // Try: "Data Flow Graph: To Here" on `title` — back through the view model and the
            // repository to the HTTP response.
            val title = "name = ${item.name}"
            text(title) + "\n" + text("id = ${item.id}")
        }
    }

    private fun text(value: String): String = "[Text] $value"
}
