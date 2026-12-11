package dev.intellijreacttree.frontend

import dev.intellijreacttree.shared.*

/** One row of the tool window tree: the component's [declaration] and the JSX [usage] that put it on this path. */
data class OutlineRow(
  val label: String,
  val kind: Kind,
  val declaration: SourceLocation? = null,
  val usage: SourceLocation? = null,
  val children: List<OutlineRow> = emptyList(),
) {
  enum class Kind { FOCUS, GROUP, COMPONENT, CYCLE, UNRESOLVED, LIBRARY, DYNAMIC, TRUNCATED }

  /** Where double-click or Enter navigates: the declaration, or the usage when there is none (library, unresolved). */
  val primaryTarget: SourceLocation? get() = declaration ?: usage
}

/**
 * Lays a snapshot out as a tree: the focus, then a "Renders" and/or "Rendered by" group nested to [maxDepth].
 * A component already on the path from the focus becomes a cycle leaf; a repeated component elsewhere is shown again.
 */
fun graphOutline(snapshot: GraphSnapshot, direction: GraphDirection, maxDepth: Int): OutlineRow? {
  val focus = snapshot.focus ?: return null
  val nodes = snapshot.nodes.associateBy { it.id }
  val focusNode = nodes[focus] ?: return null
  val ordered = snapshot.edges.sortedWith(compareBy({ it.usage.fileUrl }, { it.usage.startOffset }))
  val rendersOf = ordered.groupBy { it.parentId }
  val renderedByOf = ordered.filter { it.childId != null }.groupBy { it.childId!! }
  var budget = MAX_ROWS

  fun name(id: ComponentId) = nodes[id]?.displayName ?: id.symbolName

  fun expand(id: ComponentId, path: Set<ComponentId>, level: Int, down: Boolean): List<OutlineRow> =
    (if (down) rendersOf[id] else renderedByOf[id]).orEmpty().map { edge ->
      if (--budget < 0) return listOf(OutlineRow("…more rows not shown", OutlineRow.Kind.TRUNCATED))
      val next = if (down) edge.childId else edge.parentId
      val props = if (down && edge.propNames.isNotEmpty()) "  (${edge.propNames.joinToString()})" else ""
      when {
        next == null -> when (edge.status) {
          ResolutionStatus.EXTERNAL -> OutlineRow("${edge.usageName} (library)", OutlineRow.Kind.LIBRARY, usage = edge.usage)
          ResolutionStatus.DYNAMIC -> OutlineRow("${edge.usageName} (dynamic)", OutlineRow.Kind.DYNAMIC, usage = edge.usage)
          else -> OutlineRow("${edge.usageName} (unresolved)", OutlineRow.Kind.UNRESOLVED, usage = edge.usage)
        }
        next in path -> OutlineRow("↻ ${name(next)} (cycle)", OutlineRow.Kind.CYCLE, nodes[next]?.declaration, edge.usage)
        else -> {
          val alias = if (down && edge.usageName != name(next)) "${edge.usageName} → " else ""
          val children = if (level < maxDepth) expand(next, path + next, level + 1, down) else emptyList()
          OutlineRow("$alias${name(next)}$props", OutlineRow.Kind.COMPONENT, nodes[next]?.declaration, edge.usage, children)
        }
      }
    }

  val groups = buildList {
    if (direction != GraphDirection.ANCESTORS) add(OutlineRow("Renders", OutlineRow.Kind.GROUP, children = expand(focus, setOf(focus), 1, down = true)))
    if (direction != GraphDirection.DESCENDANTS) add(OutlineRow("Rendered by", OutlineRow.Kind.GROUP, children = expand(focus, setOf(focus), 1, down = false)))
  }
  return OutlineRow(focusNode.displayName, OutlineRow.Kind.FOCUS, focusNode.declaration, children = groups)
}

private const val MAX_ROWS = 2000
