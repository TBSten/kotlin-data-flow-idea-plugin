# test-project

Sample Kotlin code to try the plugin against. Open this repository in the sandbox IDE
(`./gradlew :idea-plugin:runIde`), put the caret on the place below and run
**Data Flow Graph: To Here / From Here** from the editor's context menu.

| File | Caret on | Direction | What to look for |
|---|---|---|---|
| `item/ItemDetailScreen.kt` | `title` in `text(title)` | To Here | The whole path back to `FakeHttpClient.get`: trims and parses are transforms, the view-model hops are dashed relays |
| `item/ItemRepository.kt` | `getItem` | From Here | One source fanning out to `ItemDetailViewModel` and `OtherViewModel` |
| `item/ItemApi.kt` | `name =` argument | To Here | Data entering from the response map |
| `pricing/PriceCalculator.kt` | `yen` | To Here | Many sources (prices, quantities, coupon, membership) merging through arithmetic and `when` |
| `relay/Relay.kt` | `holder.value` | To Here | A chain that only hands the value on: every middle node is faint and dashed |
| `lambda/Lambdas.kt` | `text` parameter of `shout` | From Here | The value flowing into a lambda and a string template |

`./gradlew :test-project:run` runs it, to show the code is real.
