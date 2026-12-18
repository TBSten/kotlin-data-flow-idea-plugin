package me.tbsten.kotlindataflow.graph

/**
 * The data-flow graph the tool window draws. PSI-free so that the headless preview and plain JUnit
 * tests can build it.
 *
 * Edges always point the way the data moves (producer → consumer), whichever direction the slice
 * was taken in.
 */
data class FlowGraph(
    val direction: SliceDirection,
    /** The element the user asked about. */
    val targetId: String,
    val nodes: List<FlowNode>,
    val edges: List<FlowEdge>,
    /** True when the slice was cut at the depth / node limit. */
    val truncated: Boolean = false,
) {
    val target: FlowNode get() = nodes.first { it.id == targetId }

    fun node(id: String): FlowNode = nodes.first { it.id == id }
}

enum class SliceDirection(val title: String, val shortTitle: String) {
    /** "Analyze Data Flow to Here": where does this value come from? */
    TO_HERE("Data flow to here", "To here"),

    /** "Analyze Data Flow from Here": where does this value go? */
    FROM_HERE("Data flow from here", "From here"),

    /**
     * Not a value flow: who calls this function (or builds this class), and who calls those, up to
     * the entry points. The nodes are call sites.
     */
    CALLED_FROM("Called from", "Called from"),
}

data class FlowNode(
    val id: String,
    /** The code of the element, on one line. */
    val code: String,
    /** The declaration that contains the element, e.g. `ItemRepository.getItem()`. */
    val container: String?,
    val kind: NodeKind,
    val role: NodeRole,
    val anchor: SourceAnchor?,
)

/**
 * [derived] is false when the value is handed on as it is (the slicer's own flow) and true when
 * [from] is an input of a computation whose result is [to] (`id` and `id.toInt()`).
 */
data class FlowEdge(val from: String, val to: String, val derived: Boolean = false)

/**
 * Where a node lives in the source: the range of the code it stands for ([offset] until
 * [endOffset]), which is what a click selects. [line] is 1-based.
 */
data class SourceAnchor(val filePath: String, val fileName: String, val offset: Int, val line: Int, val endOffset: Int = offset)

/** What the element is syntactically. Decides whether the node changes the value. */
enum class NodeKind(val label: String, val transformsValue: Boolean) {
    LITERAL("literal", true),
    STRING_TEMPLATE("template", true),
    CALL("call", true),
    CONSTRUCTOR_CALL("constructor", true),
    OPERATOR("operator", true),
    FUNCTION("function", false),
    PARAMETER("parameter", false),
    PROPERTY("property", false),
    LOCAL_VARIABLE("variable", false),
    ARGUMENT("argument", false),
    RETURN("return", false),
    ASSIGNMENT("assignment", false),
    REFERENCE("reference", false),
    OTHER("expression", false),
}

/**
 * How the node is drawn. The "interesting" roles are emphasized, a mere relay is drawn faintly
 * with a dashed border.
 */
enum class NodeRole(val label: String) {
    /** Where the value is born: nothing flows into it. */
    SOURCE("source"),

    /** Where the value ends up: nothing flows out of it. */
    SINK("sink"),

    /** The value is changed here (call, operator, template, ...). */
    TRANSFORM("transform"),

    /** The value is only handed on (assignment, parameter, return, ...). */
    PASS_THROUGH("pass-through"),
}
