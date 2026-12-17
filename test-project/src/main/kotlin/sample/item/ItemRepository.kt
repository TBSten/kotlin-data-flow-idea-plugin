package sample.item

class ItemRepository(private val httpClient: FakeHttpClient) {

    // Try: "Data Flow Graph: From Here" on `getItem` — it fans out to two view models.
    fun getItem(): Item = httpClient.get("https://api.example.com/item").toItemApiResponse().toDomain()
}
