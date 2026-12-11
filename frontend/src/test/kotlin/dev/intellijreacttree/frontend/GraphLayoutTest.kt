package dev.intellijreacttree.frontend

import dev.intellijreacttree.shared.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Rectangle

class GraphLayoutTest {
  private var nextOffset = 0

  private fun id(name: String) = ComponentId("file:///$name.tsx", 0, name)

  private fun edge(parent: String, child: String?, usageName: String = child!!, props: List<String> = emptyList(), status: ResolutionStatus = ResolutionStatus.RESOLVED, cycle: Boolean = false): ComponentEdge {
    val offset = ++nextOffset
    return ComponentEdge("o$offset", id(parent), child?.let(::id), SourceLocation("file:///$parent.tsx", offset, offset + 1), usageName, props, status, cycle)
  }

  private fun snapshot(focus: String, edges: List<ComponentEdge>, props: Map<String, List<String>> = emptyMap()): GraphSnapshot {
    val names = (listOf(focus) + edges.flatMap { listOfNotNull(it.parentId.symbolName, it.childId?.symbolName) }).distinct()
    val nodes = names.map { GraphNode(id(it), it, SourceLocation(id(it).fileUrl, 0, it.length), ComponentClassification.FUNCTION, propNames = props[it].orEmpty()) }
    return GraphSnapshot(state = GraphResultState.COMPLETE, focus = id(focus), nodes = nodes, edges = edges)
  }

  private fun layout(snapshot: GraphSnapshot, direction: GraphDirection = GraphDirection.DESCENDANTS, depth: Int = 5) =
    layoutGraph(snapshot, direction, depth) { text, bold -> text.length * (if (bold) 8 else 7) }

  private fun GraphLayout.layers() = nodes.associate { it.label to it.layer }
  private fun GraphLayout.edgesInto(label: String) = edges.filter { e -> nodes.single { it.key == e.to }.label == label }

  @Test fun diamondIsOneNodeWithTwoIncomingEdges() {
    val graph = layout(snapshot("App", listOf(edge("App", "B"), edge("App", "C"), edge("B", "D"), edge("C", "D"))))
    assertEquals(listOf("App", "B", "C", "D"), graph.nodes.map { it.label }.sorted())
    assertEquals(mapOf("App" to 0, "B" to 1, "C" to 1, "D" to 2), graph.layers())
    assertEquals(setOf("B", "C"), graph.edgesInto("D").map { e -> graph.nodes.single { it.key == e.from }.label }.toSet())
  }

  @Test fun eachComponentAppearsOnceEvenWhenRenderedFromManyPlaces() {
    val graph = layout(snapshot("App", listOf(edge("App", "Layout"), edge("Layout", "Button"), edge("App", "Button"), edge("Layout", "Icon"), edge("Button", "Icon"))))
    assertEquals(graph.nodes.size, graph.nodes.map { it.key }.distinct().size)
    assertEquals(graph.nodes.size, graph.nodes.map { it.label }.distinct().size)
  }

  @Test fun cycleEdgeIsMarkedBack() {
    val graph = layout(snapshot("A", listOf(edge("A", "B", cycle = true), edge("B", "A", cycle = true))), depth = 10)
    assertEquals(mapOf("A" to 0, "B" to 1), graph.layers())
    assertEquals(mapOf("A>B" to false, "B>A" to true), graph.edges.associate { e -> "${label(graph, e.from)}>${label(graph, e.to)}" to e.back })
  }

  @Test fun backEdgeLoopsBesideItsTwoBoxesWhenNothingBlocks() {
    val wide = listOf("Sibling1", "Sibling2", "Sibling3", "Sibling4").map { edge("A", it) }
    val graph = layout(snapshot("A", listOf(edge("A", "B", cycle = true), edge("B", "A", cycle = true)) + wide), depth = 10)
    val back = graph.edges.single { it.back }
    val ends = graph.nodes.filter { it.label in setOf("A", "B") }.map { it.bounds }
    val (minX, maxX) = back.points.minOf { it.x } to back.points.maxOf { it.x }
    assertTrue("loop starts at $minX, boxes at ${ends.minOf { it.x }}", minX >= ends.minOf { it.x } - LOCAL)
    assertTrue("loop ends at $maxX, boxes end at ${ends.maxOf { it.x + it.width }}", maxX <= ends.maxOf { it.x + it.width } + LOCAL)
    assertTrue(graph.width - maxX > LOCAL || minX > LOCAL) // not the graph's outer frame
  }

  @Test fun backEdgeWidensOnlyPastTheBoxThatBlocksIt() {
    val edges = listOf(
      edge("X", "MiddleComponentWithAVeryLongName", cycle = true),
      edge("MiddleComponentWithAVeryLongName", "Y", cycle = true),
      edge("Y", "X", cycle = true),
      edge("X", "FarRightSiblingWithAnEvenLongerName"),
    )
    val graph = layout(snapshot("X", edges), depth = 10)
    val back = graph.edges.single { it.back }
    val middle = graph.nodes.single { it.label.startsWith("Middle") }.bounds
    val others = graph.nodes.filter { it.label != "X" && it.label != "Y" }.map { it.bounds }
    back.points.zipWithNext().forEach { (a, b) ->
      others.forEach { assertFalse("segment $a-$b crosses $it", it.intersectsLine(a.x.toDouble(), a.y.toDouble(), b.x.toDouble(), b.y.toDouble())) }
    }
    val lane = back.points[1].x
    assertTrue("lane $lane is not just outside $middle", lane < middle.x && lane >= middle.x - LOCAL || lane > middle.x + middle.width && lane <= middle.x + middle.width + LOCAL)
  }

  @Test fun selfRenderIsABackEdge() {
    val graph = layout(snapshot("Tree", listOf(edge("Tree", "Tree", cycle = true))))
    assertTrue(graph.edges.single().back)
  }

  @Test fun layersFollowDirectionAndDepth() {
    val chain = snapshot("F", listOf(edge("G", "P"), edge("P", "F"), edge("F", "C"), edge("C", "GC")))
    assertEquals(mapOf("F" to 0, "C" to 1), layout(chain, GraphDirection.DESCENDANTS, 1).layers())
    assertEquals(mapOf("F" to 0, "C" to 1, "GC" to 2), layout(chain, GraphDirection.DESCENDANTS, 2).layers())
    assertEquals(mapOf("F" to 0, "P" to -1, "G" to -2), layout(chain, GraphDirection.ANCESTORS, 2).layers())
    assertEquals(mapOf("F" to 0, "P" to -1, "C" to 1), layout(chain, GraphDirection.BOTH, 1).layers())
    val both = layout(chain, GraphDirection.BOTH, 2)
    val top = both.nodes.sortedBy { it.y }.map { it.label }
    assertEquals(listOf("G", "P", "F", "C", "GC"), top)
  }

  @Test fun shortcutEdgePushesTheChildBelowItsDeepestParentAndRoutesAroundTheMiddleLayer() {
    val graph = layout(snapshot("App", listOf(edge("App", "Layout"), edge("Layout", "Button"), edge("App", "Button"))))
    assertEquals(mapOf("App" to 0, "Layout" to 1, "Button" to 2), graph.layers())
    assertTrue(graph.edges.none { it.back })
    val shortcut = graph.edges.single { label(graph, it.from) == "App" && label(graph, it.to) == "Button" }
    val layout = graph.nodes.single { it.label == "Layout" }.bounds
    shortcut.points.zipWithNext().forEach { (a, b) -> assertFalse("segment $a-$b crosses Layout", layout.intersectsLine(a.x.toDouble(), a.y.toDouble(), b.x.toDouble(), b.y.toDouble())) }
  }

  @Test fun noBoxesOverlap() {
    val children = (1..9).map { "Child$it".repeat(1 + it % 3) }
    val props = children.associateWith { name -> (1..(name.length % 8)).map { "prop$it" } }
    val graph = layout(snapshot("Focus", children.map { edge("Focus", it) } + edge(children[0], children[1]) + edge(children[2], "Leaf"), props))
    graph.nodes.forEach { a -> graph.nodes.filter { it !== a }.forEach { b -> assertFalse("${a.label} overlaps ${b.label}", a.bounds.intersects(b.bounds)) } }
    graph.nodes.forEach { assertTrue(Rectangle(0, 0, graph.width, graph.height).contains(it.bounds)) }
  }

  @Test fun unresolvedLibraryAndDynamicUsagesBecomeSyntheticLeaves() {
    val graph = layout(snapshot("App", listOf(
      edge("App", null, "Missing", status = ResolutionStatus.UNRESOLVED),
      edge("App", null, "Missing", status = ResolutionStatus.UNRESOLVED),
      edge("App", null, "LibButton", status = ResolutionStatus.EXTERNAL),
      edge("App", null, "Dyn", status = ResolutionStatus.DYNAMIC),
    )))
    val leaves = graph.nodes.filter { it.node == null }
    assertEquals(mapOf("Missing" to LayoutNode.Kind.UNRESOLVED, "LibButton" to LayoutNode.Kind.LIBRARY, "Dyn" to LayoutNode.Kind.DYNAMIC), leaves.associate { it.label to it.kind })
    assertTrue(leaves.all { it.layer == 1 && it.target != null && it.target!!.fileUrl == "file:///App.tsx" })
    assertEquals(2, graph.edgesInto("Missing").single().edges.size)
  }

  @Test fun repeatedUsagesCollapseIntoOneEdgeWithMergedPassedProps() {
    val graph = layout(snapshot("App", listOf(edge("App", "Button", props = listOf("label")), edge("App", "Button", "Btn", listOf("label", "onClick")))))
    val edge = graph.edges.single()
    assertEquals(2, edge.edges.size)
    assertEquals("label, onClick ×2", edge.label)
  }

  @Test fun boxesListDeclaredPropsAndCapLongLists() {
    val props = (1..9).map { "p$it" }
    val graph = layout(snapshot("Big", listOf(edge("Big", "Small")), mapOf("Big" to props, "Small" to listOf("only"))))
    val big = graph.nodes.single { it.label == "Big" }
    assertEquals(props, big.declaredProps)
    assertEquals(listOf("p1", "p2", "p3", "p4", "p5", "+4 more"), big.propLines)
    assertEquals(listOf("only"), graph.nodes.single { it.label == "Small" }.propLines)
    assertTrue(big.height > graph.nodes.single { it.label == "Small" }.height)
  }

  @Test fun edgeWithoutPassedPropsHasNoLabel() {
    val edge = layout(snapshot("App", listOf(edge("App", "Panel")))).edges.single()
    assertEquals("", edge.label)
    assertNull(edge.labelBounds)
  }

  @Test fun noFocusMeansEmptyLayout() {
    assertTrue(layout(GraphSnapshot(state = GraphResultState.UNSUPPORTED_FOCUS)).nodes.isEmpty())
  }

  private companion object { const val LOCAL = 30 }

  private fun label(graph: GraphLayout, key: String) = graph.nodes.single { it.key == key }.label
}
