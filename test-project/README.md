# test-project

Sample Kotlin code to try the plugin against. Open this repository in the sandbox IDE
(`./gradlew :idea-plugin:runIde`), put the caret on the place below and run
**Data Flow Graph: To Here / From Here / Called From** from the editor's context menu.

| File | Caret on | Direction | What to look for |
|---|---|---|---|
| `item/ItemDetailScreen.kt` | `item` in `val item = state.item` | To Here | The path back through the view model and the repository to `toDomain()`, where the `Item` is built. The view-model hops are dashed relays |
| `item/ItemRepository.kt` | `getItem` | From Here | One source fanning out to `ItemDetailViewModel` and `OtherViewModel` |
| `item/ItemApi.kt` | `name =` argument | To Here | Data entering from the response map |
| `pricing/PriceCalculator.kt` | `yen` | To Here | Many sources (prices, quantities, coupon, membership) merging through arithmetic and `when` |
| `relay/Relay.kt` | `holder.value` | To Here | A chain that only hands the value on: every middle node is faint and dashed |
| `ui/Cart.kt` | `quantity` of `CartItem` | To Here | Where a data class field is set: the constructor default, `copy()` in `increase()` |
| `ui/Cart.kt` | `addToCart` / `CartRepository.add` / `InMemoryCartRepository.add` | Called From | Which place in the UI ends up calling a view model function: `CartScreen.render()` click handlers, up to the entry point |
| `item/Item.kt` | `id` of `Item` | To Here | `id.toInt()` and `ItemApiResponse.id` are both origins: the chain goes through the call into the API response |
| `lambda/Lambdas.kt` | `text` parameter of `shout` | From Here | The value flowing into a lambda and a string template |

`./gradlew :test-project:run` runs it, to show the code is real.
