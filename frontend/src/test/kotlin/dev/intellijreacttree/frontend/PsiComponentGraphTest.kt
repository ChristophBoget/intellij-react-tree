package dev.intellijreacttree.frontend

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import dev.intellijreacttree.shared.GraphDirection
import dev.intellijreacttree.shared.GraphResultState
import dev.intellijreacttree.shared.GraphSnapshot
import dev.intellijreacttree.shared.ResolutionStatus

/** Drives focusAt + GraphTraversal over PsiComponentGraph on the fixture in testData/graph. */
class PsiComponentGraphTest : BasePlatformTestCase() {
  override fun getTestDataPath() = "src/test/testData"

  override fun setUp() {
    super.setUp()
    myFixture.copyDirectoryToProject("graph", "")
  }

  private fun graph(file: String, caretAt: String, direction: GraphDirection, depth: Int): GraphSnapshot {
    val psi = myFixture.configureFromTempProjectFile(file)
    val offset = psi.text.indexOf(caretAt)
    assertTrue("'$caretAt' not in $file", offset >= 0)
    return snapshotAt(project, psi, offset, direction, depth)
  }

  private fun focusName(file: String, caretAt: String): String? {
    val psi = myFixture.configureFromTempProjectFile(file)
    return PsiComponentGraph(project).focusAt(psi, psi.text.indexOf(caretAt))?.symbolName
  }

  private fun outline(snapshot: GraphSnapshot, direction: GraphDirection, depth: Int): List<String> {
    fun lines(row: OutlineRow, indent: String): List<String> = listOf(indent + row.label) + row.children.flatMap { lines(it, "$indent  ") }
    return lines(graphOutline(snapshot, direction, depth)!!, "")
  }

  fun testImportedTagsResolveToTheirDeclarations() {
    val edges = graph("App.tsx", "<div>", GraphDirection.DESCENDANTS, 1).edges.associateBy { it.usageName }
    fun resolved(usage: String) = edges.getValue(usage).let { Triple(it.status, it.childId?.symbolName, it.childId?.fileUrl?.substringAfterLast('/')) }
    assertEquals(Triple(ResolutionStatus.RESOLVED, "Button", "Button.tsx"), resolved("Button")) // default import
    assertEquals(Triple(ResolutionStatus.RESOLVED, "Button", "Button.tsx"), resolved("Btn")) // { Button as Btn }
    assertEquals(edges.getValue("Button").childId, edges.getValue("Btn").childId)
    assertEquals(Triple(ResolutionStatus.RESOLVED, "Fancy", "Wrapped.tsx"), resolved("Fancy")) // memo(...)
    assertEquals(Triple(ResolutionStatus.RESOLVED, "Field", "Wrapped.tsx"), resolved("Field")) // forwardRef(...)
    assertEquals(Triple(ResolutionStatus.RESOLVED, "A", "Cycle.tsx"), resolved("A"))
    assertEquals(Triple(ResolutionStatus.RESOLVED, "Panel", "Ui.tsx"), resolved("Ui.Panel"))
    assertEquals(Triple(ResolutionStatus.UNRESOLVED, null, null), resolved("Missing"))
    assertEquals(Triple(ResolutionStatus.EXTERNAL, null, null), resolved("LibButton"))
    assertEquals(listOf("label", "onClick"), edges.getValue("Btn").propNames)
  }

  fun testDescendantsNestToTheRequestedDepth() {
    val depthTwo = listOf(
      "App",
      "  Renders",
      "    Button  (label)",
      "      Icon  (glyph)",
      "    Btn → Button  (label, onClick)",
      "      Icon  (glyph)",
      "    Fancy",
      "      Icon  (glyph)",
      "    Field",
      "    A",
      "      B",
      "    Missing (unresolved)",
      "    Ui.Panel → Panel",
      "    LibButton (library)",
    )
    assertEquals(depthTwo, outline(graph("App.tsx", "<div>", GraphDirection.DESCENDANTS, 2), GraphDirection.DESCENDANTS, 2))
    val depthOne = depthTwo.filterNot { it.startsWith("      ") }
    assertEquals(depthOne, outline(graph("App.tsx", "<div>", GraphDirection.DESCENDANTS, 1), GraphDirection.DESCENDANTS, 1))
  }

  fun testAncestorsOfButtonIncludeEveryImporter() {
    val snapshot = graph("Button.tsx", "<button", GraphDirection.ANCESTORS, 3)
    assertEquals(listOf("Button", "  Rendered by", "    App", "    App", "    Toolbar"), outline(snapshot, GraphDirection.ANCESTORS, 3))
    assertEquals(setOf("Button", "App", "Toolbar"), snapshot.nodes.map { it.id.symbolName }.toSet())
  }

  fun testBothDirectionsShowRendersAndRenderedBy() {
    val snapshot = graph("Icon.tsx", "<span>", GraphDirection.BOTH, 2)
    assertEquals(
      listOf("Icon", "  Renders", "  Rendered by", "    Button", "      App", "      App", "      Toolbar", "    Fancy", "      App"),
      outline(snapshot, GraphDirection.BOTH, 2),
    )
  }

  fun testCycleTerminates() {
    val snapshot = graph("Cycle.tsx", "<B />", GraphDirection.DESCENDANTS, 10)
    assertEquals(GraphResultState.COMPLETE, snapshot.state)
    assertEquals(listOf("A>B" to true, "B>A" to true), snapshot.edges.map { "${it.parentId.symbolName}>${it.childId?.symbolName}" to it.isCycle })
    assertEquals(listOf("A", "  Renders", "    B", "      ↻ A (cycle)"), outline(snapshot, GraphDirection.DESCENDANTS, 10))
  }

  fun testCaretSelectsTheEnclosingComponent() {
    assertEquals("Button", focusName("Button.tsx", "<Icon glyph"))
    assertEquals("Button", focusName("Button.tsx", "Button(props"))
    assertEquals("Fancy", focusName("Wrapped.tsx", "<Icon glyph"))
    assertEquals("Field", focusName("Wrapped.tsx", "<input"))
    assertEquals("Toolbar", focusName("Toolbar.tsx", "<Button"))
    assertNull(focusName("Button.tsx", "import"))
    assertEquals(GraphResultState.UNSUPPORTED_FOCUS, graph("Button.tsx", "import", GraphDirection.BOTH, 3).state)
  }
}
