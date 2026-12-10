package dev.intellijreacttree.backend

import dev.intellijreacttree.shared.*
import java.util.ArrayDeque

/** Platform-independent bounded traversal. PSI extraction supplies direct occurrence edges. */
class GraphTraversal(private val directEdges: (ComponentId, GraphDirection) -> List<ComponentEdge>) {
  fun build(query: GraphQuery, knownNodes: Map<ComponentId, GraphNode>): GraphSnapshot {
    val nodes = linkedMapOf<ComponentId, GraphNode>()
    val edges = linkedMapOf<String, ComponentEdge>()
    val warnings = mutableListOf<GraphWarning>()
    val queue = ArrayDeque<Pair<ComponentId, Int>>()
    val expanded = mutableSetOf<ComponentId>()
    val focusNode = knownNodes[query.focus]
      ?: return GraphSnapshot(state = GraphResultState.UNSUPPORTED_FOCUS, warnings = listOf(GraphWarning("unsupported-focus", "The selected symbol is not a supported React component.")))
    nodes.putIfAbsent(query.focus, focusNode)
    queue += query.focus to 0
    while (queue.isNotEmpty()) {
      val (current, depth) = queue.removeFirst()
      if (!expanded.add(current)) continue
      if (depth >= query.maxDepth) continue
      val directions = when (query.direction) { GraphDirection.BOTH -> listOf(GraphDirection.ANCESTORS, GraphDirection.DESCENDANTS); else -> listOf(query.direction) }
      for (direction in directions) for (edge in directEdges(current, direction)) {
        if (edges.size >= query.maxEdges) return partial(query, nodes, edges, warnings, "edge-budget")
        edges.putIfAbsent(edge.occurrenceId, edge)
        edge.childId?.let { target ->
          knownNodes[target]?.let { nodes.putIfAbsent(target, it) }
          if (nodes.size > query.maxNodes) return partial(query, nodes, edges, warnings, "node-budget")
          if (target == current || target in expanded) continue
          if (depth + 1 <= query.maxDepth) queue += target to depth + 1
        }
      }
    }
    return GraphSnapshot(state = GraphResultState.COMPLETE, focus = query.focus, nodes = nodes.values.toList(), edges = edges.values.toList(), warnings = warnings)
  }
  private fun partial(q: GraphQuery, n: Map<ComponentId, GraphNode>, e: Map<String, ComponentEdge>, w: MutableList<GraphWarning>, code: String): GraphSnapshot {
    w += GraphWarning(code, "Analysis stopped at the configured ${code.removeSuffix("-budget")} budget.")
    return GraphSnapshot(state = GraphResultState.PARTIAL, focus = q.focus, nodes = n.values.toList(), edges = e.values.toList(), warnings = w, truncated = true)
  }
}
