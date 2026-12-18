package me.tbsten.kotlindataflow.graph

/**
 * A slicer result reduced to plain data: the tree IntelliJ's "Analyze Data Flow" shows, one node per
 * usage. [children] are the next steps of the slice: for [SliceDirection.TO_HERE] the places the
 * value comes from, for [SliceDirection.FROM_HERE] the places it goes to.
 */
data class SliceTreeNode(
    val code: String,
    val container: String?,
    val kind: NodeKind,
    val anchor: SourceAnchor?,
    val children: List<SliceTreeNode> = emptyList(),
    /** True when this is not the slicer's next step but an input of (or the result of) the parent's computation. */
    val derived: Boolean = false,
) {
    /** Two usages of the same piece of code are one graph node. */
    val key: String
        get() = anchor?.let { "${it.filePath}:${it.offset}-${it.endOffset}" } ?: "$container:$code"
}
