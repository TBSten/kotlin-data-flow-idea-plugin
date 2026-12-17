package sample.item

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

sealed interface ItemDetailUiState {
    data object Loading : ItemDetailUiState
    data class Stable(val item: Item) : ItemDetailUiState
}

class ItemDetailViewModel(private val repository: ItemRepository) {
    private val _uiState = MutableStateFlow<ItemDetailUiState>(ItemDetailUiState.Loading)
    val uiState: StateFlow<ItemDetailUiState> = _uiState

    fun load() {
        val item = repository.getItem()
        _uiState.value = ItemDetailUiState.Stable(item = item)
    }
}

class OtherViewModel(private val repository: ItemRepository) {
    var lastName: String = ""
        private set

    fun doSomething() {
        val item = repository.getItem()
        lastName = item.name
    }
}
