package sample.item

/** A stand-in for an HTTP client: the place where outside data enters the app. */
class FakeHttpClient {
    fun get(url: String): Response = Response(body = mapOf("id" to "42", "name" to "  Kotlin Mug  ", "price" to "1200"))
}

class Response(val body: Map<String, String>)

/** The wire format, as the API returns it. */
data class ItemApiResponse(val id: String, val name: String, val price: String)

// Try: "Data Flow Graph: To Here" on `name` of the constructor call below.
fun Response.toItemApiResponse(): ItemApiResponse {
    val response = this
    return ItemApiResponse(
        id = response.body.getValue("id"),
        name = response.body.getValue("name"),
        price = response.body.getValue("price"),
    )
}
