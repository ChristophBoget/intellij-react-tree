package dev.intellijreacttree.backend

import dev.intellijreacttree.shared.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GraphTraversalTest {
  private fun id(name: String) = ComponentId("file:///$name.tsx", 0, name)

  /** A render graph given as "Parent>Child" pairs; a child of "?" is an unresolved tag. */
  private fun graph(vararg pairs: String): GraphTraversal {
    val edges = pairs.mapIndexed { i, pair ->
      val (parent, child) = pair.split(">")
      val childId = if (child == "?") null else id(child)
      ComponentEdge("e$i:$pair", id(parent), childId, SourceLocation("file:///$parent.tsx", i, i + 1), child,
        status = if (childId == null) ResolutionStatus.UNRESOLVED else ResolutionStatus.RESOLVED)
    }
    val names = pairs.flatMap { it.split(">") }.filter { it != "?" }.toSet()
    val nodes = names.associate { id(it) to GraphNode(id(it), it, SourceLocation("file:///$it.tsx", 0, 1)) }
    return GraphTraversal(nodes::get) { current, direction ->
      edges.filter { if (direction == GraphDirection.ANCESTORS) it.childId == current else it.parentId == current }
    }
  }

  private fun GraphSnapshot.pairs() = edges.map { "${it.parentId.symbolName}>${it.childId?.symbolName ?: "?"}" }.toSet()
  private fun GraphSnapshot.names() = nodes.map { it.id.symbolName }.toSet()

  @Test fun `descendants stop at the requested depth`() {
    val result = graph("A>B", "B>C", "C>D").build(GraphQuery(id("A"), GraphDirection.DESCENDANTS, maxDepth = 2))
    assertEquals(GraphResultState.COMPLETE, result.state)
    assertEquals(setOf("A>B", "B>C"), result.pairs())
    assertEquals(setOf("A", "B", "C"), result.names())
  }

  @Test fun `ancestors walk up through parents`() {
    val result = graph("App>Page", "Page>Button", "Button>Icon").build(GraphQuery(id("Button"), GraphDirection.ANCESTORS, maxDepth = 5))
    assertEquals(setOf("Page>Button", "App>Page"), result.pairs())
    assertEquals(setOf("Button", "Page", "App"), result.names())
  }

  @Test fun `both directions exclude siblings`() {
    val result = graph("App>Button", "App>Sibling", "Button>Icon").build(GraphQuery(id("Button"), GraphDirection.BOTH, maxDepth = 5))
    assertEquals(setOf("App>Button", "Button>Icon"), result.pairs())
  }

  @Test fun `cycle terminates and marks only cycle edges`() {
    val result = graph("A>B", "B>A", "B>C").build(GraphQuery(id("A"), GraphDirection.DESCENDANTS, maxDepth = 50))
    assertEquals(GraphResultState.COMPLETE, result.state)
    assertEquals(setOf("A>B", "B>A"), result.edges.filter { it.isCycle }.map { "${it.parentId.symbolName}>${it.childId?.symbolName}" }.toSet())
    assertEquals(setOf("A>B", "B>A", "B>C"), result.pairs())
  }

  @Test fun `diamond is not a cycle`() {
    val result = graph("A>B", "A>C", "B>D", "C>D").build(GraphQuery(id("A"), GraphDirection.DESCENDANTS, maxDepth = 5))
    assertTrue(result.edges.none { it.isCycle })
    assertEquals(4, result.edges.size)
  }

  @Test fun `unresolved child is kept as an edge without a node`() {
    val result = graph("A>?", "A>B").build(GraphQuery(id("A"), GraphDirection.DESCENDANTS))
    val unresolved = result.edges.single { it.usageName == "?" }
    assertNull(unresolved.childId)
    assertEquals(ResolutionStatus.UNRESOLVED, unresolved.status)
    assertEquals(setOf("A", "B"), result.names())
  }

  @Test fun `unknown focus is unsupported`() {
    val result = graph("A>B").build(GraphQuery(id("Nope")))
    assertEquals(GraphResultState.UNSUPPORTED_FOCUS, result.state)
  }

  @Test fun `honours edge budget`() {
    val result = graph("A>B", "A>C").build(GraphQuery(id("A"), GraphDirection.DESCENDANTS, maxEdges = 1))
    assertEquals(GraphResultState.PARTIAL, result.state)
    assertEquals(1, result.edges.size)
    assertTrue(result.truncated)
  }
}
