package dev.intellijreacttree.backend

import dev.intellijreacttree.shared.*
import kotlin.test.Test
import kotlin.test.assertEquals

class GraphTraversalTest {
  @Test fun `honours edge budget`() {
    val root = ComponentId("a", 0, "A"); val child = ComponentId("b", 0, "B")
    val nodes = listOf(root, child).associateWith { GraphNode(it, it.symbolName, SourceLocation(it.fileUrl, 0, 1)) }
    val edge = ComponentEdge("a:1", root, child, SourceLocation("a", 1, 2), "B", status = ResolutionStatus.RESOLVED)
    val result = GraphTraversal { _, _ -> listOf(edge) }.build(GraphQuery(root, GraphDirection.DESCENDANTS, maxEdges = 0), nodes)
    assertEquals(GraphResultState.PARTIAL, result.state)
  }
}
