package dev.intellijreacttree.backend

import dev.intellijreacttree.shared.*
import java.util.ArrayDeque

/**
 * Platform-independent bounded traversal over direct render edges.
 *
 * `directEdges(id, DESCENDANTS)` returns the edges whose `parentId == id`; `directEdges(id, ANCESTORS)` returns the
 * edges whose `childId == id`. Each requested direction is walked breadth-first from the focus on its own, so BOTH
 * never mixes siblings into the result. An edge is a cycle edge when its parent and child render each other,
 * directly or through other discovered edges.
 */
class GraphTraversal(
  private val nodeOf: (ComponentId) -> GraphNode?,
  private val directEdges: (ComponentId, GraphDirection) -> List<ComponentEdge>,
) {
  fun build(query: GraphQuery): GraphSnapshot {
    val focusNode = nodeOf(query.focus) ?: return GraphSnapshot(
      state = GraphResultState.UNSUPPORTED_FOCUS,
      warnings = listOf(GraphWarning("unsupported-focus", "The selected symbol is not a supported React component.")),
    )
    val nodes = linkedMapOf(query.focus to focusNode)
    val edges = linkedMapOf<String, ComponentEdge>()
    val directions = if (query.direction == GraphDirection.BOTH) listOf(GraphDirection.DESCENDANTS, GraphDirection.ANCESTORS) else listOf(query.direction)
    val stop = directions.firstNotNullOfOrNull { walk(query, it, nodes, edges) }
    val marked = markCycles(edges.values)
    if (stop == null) return GraphSnapshot(state = GraphResultState.COMPLETE, focus = query.focus, nodes = nodes.values.toList(), edges = marked)
    val warning = GraphWarning(stop, "Analysis stopped at the configured ${stop.removeSuffix("-budget")} budget.")
    return GraphSnapshot(state = GraphResultState.PARTIAL, focus = query.focus, nodes = nodes.values.toList(), edges = marked, warnings = listOf(warning), truncated = true)
  }

  /** Returns the exhausted budget's code, or null when the walk finished. */
  private fun walk(query: GraphQuery, direction: GraphDirection, nodes: MutableMap<ComponentId, GraphNode>, edges: MutableMap<String, ComponentEdge>): String? {
    val discovered = mutableSetOf(query.focus)
    val queue = ArrayDeque(listOf(query.focus to 0))
    while (queue.isNotEmpty()) {
      val (current, depth) = queue.removeFirst()
      if (depth >= query.maxDepth) continue
      for (edge in directEdges(current, direction)) {
        if (edge.occurrenceId !in edges && edges.size >= query.maxEdges) return "edge-budget"
        edges.putIfAbsent(edge.occurrenceId, edge)
        val next = (if (direction == GraphDirection.ANCESTORS) edge.parentId else edge.childId) ?: continue
        if (!discovered.add(next)) continue
        val node = nodeOf(next) ?: continue
        if (next !in nodes && nodes.size >= query.maxNodes) return "node-budget"
        nodes[next] = node
        queue += next to depth + 1
      }
    }
    return null
  }

  private fun markCycles(edges: Collection<ComponentEdge>): List<ComponentEdge> {
    val component = stronglyConnectedComponents(edges.mapNotNull { e -> e.childId?.let { e.parentId to it } })
    return edges.map { e ->
      val child = e.childId
      val cyclic = child != null && (child == e.parentId || component[child] == component[e.parentId])
      if (cyclic) e.copy(isCycle = true) else e
    }
  }

  /** Tarjan's algorithm; maps every vertex to the index of its strongly connected component. */
  private fun stronglyConnectedComponents(arcs: List<Pair<ComponentId, ComponentId>>): Map<ComponentId, Int> {
    val successors = arcs.groupBy({ it.first }, { it.second })
    val vertices = arcs.flatMap { listOf(it.first, it.second) }.toSet()
    val index = mutableMapOf<ComponentId, Int>()
    val low = mutableMapOf<ComponentId, Int>()
    val stack = ArrayDeque<ComponentId>()
    val onStack = mutableSetOf<ComponentId>()
    val result = mutableMapOf<ComponentId, Int>()
    var counter = 0
    var components = 0
    fun visit(v: ComponentId) {
      index[v] = counter; low[v] = counter; counter++
      stack.push(v); onStack += v
      for (w in successors[v].orEmpty()) {
        if (w !in index) { visit(w); low[v] = minOf(low.getValue(v), low.getValue(w)) }
        else if (w in onStack) low[v] = minOf(low.getValue(v), index.getValue(w))
      }
      if (low[v] == index[v]) {
        do { val w = stack.pop(); onStack -= w; result[w] = components } while (w != v)
        components++
      }
    }
    vertices.forEach { if (it !in index) visit(it) }
    return result
  }
}
