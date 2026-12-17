package sample.lambda

/** Data moving through lambdas and higher-order functions. */
fun shoutedNames(names: List<String>): String {
    val shouted = names.map { name -> shout(name) }
    return shouted.joinToString(separator = ", ")
}

// Try: "Data Flow Graph: From Here" on `text` — into the lambda result and the string template.
fun shout(text: String): String = text.let { it.uppercase() + "!" }

fun <T> withLogging(value: T, log: (T) -> Unit): T {
    log(value)
    return value
}

fun loggedGreeting(): String = withLogging("hello") { println("log: $it") }
