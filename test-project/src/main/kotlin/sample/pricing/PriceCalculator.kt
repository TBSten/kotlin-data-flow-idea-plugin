package sample.pricing

/** Several sources (unit prices, quantities, coupon, membership) merging through arithmetic. */
data class CartLine(val unitPrice: Int, val quantity: Int)

data class Cart(val lines: List<CartLine>, val couponCode: String?)

class PriceCalculator(private val taxRate: Double = 0.1) {

    fun subtotal(cart: Cart): Int {
        var sum = 0
        for (line in cart.lines) {
            sum += line.unitPrice * line.quantity
        }
        return sum
    }

    fun discount(cart: Cart, isMember: Boolean): Int {
        val couponOff = when (cart.couponCode) {
            "WINTER" -> 500
            null -> 0
            else -> 100
        }
        val memberOff = if (isMember) 200 else 0
        return couponOff + memberOff
    }

    fun total(cart: Cart, isMember: Boolean): Int {
        val beforeTax = (subtotal(cart) - discount(cart, isMember)).coerceAtLeast(0)
        val tax = (beforeTax * taxRate).toInt()
        return beforeTax + tax
    }

    // Try: "Data Flow Graph: To Here" on `yen` — the graph merges every source of the total.
    fun totalLabel(cart: Cart, isMember: Boolean): String {
        val yen = total(cart, isMember)
        return "Total: ¥$yen"
    }
}
