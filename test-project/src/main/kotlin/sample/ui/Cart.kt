package sample.ui

/**
 * "Where is this field set?" / "Where is this function called from?" / "Which place in the UI ends
 * up calling this view model function?" Try:
 *  - To Here on `quantity` of [CartItem]: set by the constructor default, `copy()` in `increase()`.
 *  - Called From on `addToCart`: `CartScreen.render()` through the button lambda.
 *  - Called From on `CartRepository.add`: the view model functions, then the screen.
 *  - Called From on `InMemoryCartRepository.add` (the implementation): the same chain, because the
 *    view model calls it through the [CartRepository] interface.
 */
data class CartItem(val id: Int, val name: String, val quantity: Int = 1)

interface CartRepository {
    fun add(item: CartItem)

    fun all(): List<CartItem>
}

class InMemoryCartRepository : CartRepository {
    private val items = mutableListOf<CartItem>()

    override fun add(item: CartItem) {
        items += item
    }

    override fun all(): List<CartItem> = items.toList()
}

class CartViewModel(private val repository: CartRepository) {
    fun addToCart(id: Int, name: String) {
        repository.add(CartItem(id = id, name = name.trim()))
    }

    fun increase(item: CartItem) {
        repository.add(item.copy(quantity = item.quantity + 1))
    }

    fun totalQuantity(): Int = repository.all().sumOf { it.quantity }
}

/** A Compose-like screen: the UI entry points are the click handlers. */
class CartScreen(private val viewModel: CartViewModel) {

    fun render(): String {
        val log = StringBuilder()
        button("Add mug") { viewModel.addToCart(1, "  Mug ") }
        button("+1", onClick = { increaseFirst() })
        log.append("total = ${viewModel.totalQuantity()}")
        return log.toString()
    }

    private fun increaseFirst() {
        viewModel.increase(CartItem(id = 1, name = "Mug"))
    }

    private fun button(label: String, onClick: () -> Unit) {
        println("[Button] $label")
        onClick()
    }
}
