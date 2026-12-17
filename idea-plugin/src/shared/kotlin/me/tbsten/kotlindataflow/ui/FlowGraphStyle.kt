package me.tbsten.kotlindataflow.ui

import androidx.compose.ui.graphics.Color
import me.tbsten.kotlindataflow.graph.NodeRole

/** How a node role looks. Relays are faint and dashed, the rest are emphasized. */
internal data class RoleStyle(
    val border: Color,
    val fill: Color,
    val borderWidth: Float,
    val dashed: Boolean,
    val contentAlpha: Float,
)

internal fun roleStyle(role: NodeRole, dark: Boolean): RoleStyle = when (role) {
    NodeRole.SOURCE -> RoleStyle(
        border = if (dark) Color(0xFF5FB865) else Color(0xFF2E8B3A),
        fill = if (dark) Color(0xFF1F3322) else Color(0xFFE6F4E7),
        borderWidth = 2.5f, dashed = false, contentAlpha = 1f,
    )
    NodeRole.SINK -> RoleStyle(
        border = if (dark) Color(0xFF6FA8FF) else Color(0xFF2F6FDB),
        fill = if (dark) Color(0xFF1C2840) else Color(0xFFE5EEFC),
        borderWidth = 2.5f, dashed = false, contentAlpha = 1f,
    )
    NodeRole.TRANSFORM -> RoleStyle(
        border = if (dark) Color(0xFFE5A33D) else Color(0xFFC77700),
        fill = if (dark) Color(0xFF3A2C14) else Color(0xFFFFF1DC),
        borderWidth = 2.5f, dashed = false, contentAlpha = 1f,
    )
    NodeRole.PASS_THROUGH -> RoleStyle(
        border = if (dark) Color(0xFF7A7E85) else Color(0xFF9AA0A6),
        fill = Color.Transparent,
        borderWidth = 1f, dashed = true, contentAlpha = 0.6f,
    )
}

/** The ring around the node the user asked about. */
internal fun targetRingColor(dark: Boolean): Color = if (dark) Color(0xFFC77DFF) else Color(0xFF8A2BE2)

internal fun edgeColor(dark: Boolean): Color = if (dark) Color(0xFF8C9096) else Color(0xFF80868B)
