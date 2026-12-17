package sample.relay

/**
 * Nothing here changes the value: every step only hands it on. The graph should draw all of the
 * middle nodes faint and dashed, with only the two ends emphasized.
 */
fun relayChain(input: String): String {
    val first = input
    val second = passOn(first)
    val holder = Holder(second)
    return unwrap(holder)
}

private fun passOn(value: String): String {
    val copy = value
    return copy
}

class Holder(val value: String)

// Try: "Data Flow Graph: To Here" on `holder.value` — a dashed chain back to `input`.
private fun unwrap(holder: Holder): String = holder.value
