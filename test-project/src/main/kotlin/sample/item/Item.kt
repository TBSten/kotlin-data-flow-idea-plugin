package sample.item

/** The domain model. Mapping from the API response trims and parses: these are transforms. */
data class Item(val id: Int, val name: String, val priceYen: Int)

fun ItemApiResponse.toDomain(): Item = Item(
    id = id.toInt(),
    name = name.trim(),
    priceYen = price.toInt(),
)
