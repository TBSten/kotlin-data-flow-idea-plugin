package sample

import kotlinx.coroutines.runBlocking
import sample.item.FakeHttpClient
import sample.item.ItemDetailScreen
import sample.item.ItemDetailViewModel
import sample.item.ItemRepository
import sample.lambda.shoutedNames
import sample.pricing.Cart
import sample.pricing.CartLine
import sample.pricing.PriceCalculator
import sample.relay.relayChain
import sample.ui.CartRepository
import sample.ui.CartScreen
import sample.ui.CartViewModel

fun main() = runBlocking {
    val viewModel = ItemDetailViewModel(ItemRepository(FakeHttpClient()))
    viewModel.load()
    println(ItemDetailScreen(viewModel).render())

    val cart = Cart(listOf(CartLine(unitPrice = 1200, quantity = 2), CartLine(unitPrice = 300, quantity = 1)), couponCode = "WINTER")
    println(PriceCalculator().totalLabel(cart, isMember = true))

    println(relayChain("hand me on"))
    println(shoutedNames(listOf("ada", "grace")))

    println(CartScreen(CartViewModel(InMemoryCartRepository())).render())
}
