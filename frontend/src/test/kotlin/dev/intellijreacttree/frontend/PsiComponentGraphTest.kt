package dev.intellijreacttree.frontend

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import dev.intellijreacttree.shared.GraphDirection
import dev.intellijreacttree.shared.GraphResultState
import dev.intellijreacttree.shared.GraphSnapshot
import dev.intellijreacttree.shared.ResolutionStatus
import dev.intellijreacttree.shared.SourceLocation
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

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

  /** Library members, project aliases of them, and context providers are not dynamic; only a variable tag is. */
  fun testOnlyTagsRenderingAVariableAreDynamic() {
    val edges = graph("Select.tsx", "<CalloutContext.Provider", GraphDirection.DESCENDANTS, 1).edges
    val actual = edges.associate { it.usageName to (it.status to it.childId?.symbolName) }
    assertEquals(
      mapOf(
        "CalloutContext.Provider" to (ResolutionStatus.EXTERNAL to null), // Provider comes from React
        "SelectPrimitive.Portal" to (ResolutionStatus.EXTERNAL to null), // import * as … from a package
        "SelectPrimitive.ItemText" to (ResolutionStatus.EXTERNAL to null),
        "SelectGroup" to (ResolutionStatus.RESOLVED to "SelectGroup"), // const SelectGroup = SelectPrimitive.Group
        "IconChevronDown" to (ResolutionStatus.EXTERNAL to null),
        "Icon" to (ResolutionStatus.DYNAMIC to null), // { icon: Icon } prop
      ),
      actual,
    )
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

  fun testDeclaredProps() {
    val declared = graph("Props.tsx", "<main>", GraphDirection.DESCENDANTS, 1).nodes.associate { it.id.symbolName to it.propNames }
    assertEquals(listOf("title", "subtitle", "children"), declared["Card"]) // props: CardProps (interface)
    assertEquals(listOf("count", "tone"), declared["Badge"]) // props: { … } & { … } (intersection alias)
    assertEquals(listOf("id", "label"), declared["Spread"]) // { id, label: text, ...rest }
    assertEquals(listOf("start", "step"), declared["Counter"]) // extends React.Component<{ … }>
    assertEquals(listOf("title", "subtitle", "children"), declared["Pure"]) // extends PureComponent<CardProps>
    assertEquals(emptyList<String>(), declared["Untyped"]) // untyped props, never destructured
    assertEquals(emptyList<String>(), declared["Dashboard"]) // no parameters

    val app = graph("App.tsx", "<div>", GraphDirection.DESCENDANTS, 1).nodes.associate { it.id.symbolName to it.propNames }
    assertEquals(listOf("label", "onClick"), app["Button"]) // destructured { label, onClick }
    assertEquals(listOf("tone"), app["Fancy"]) // memo(function ({ tone }) …)
    assertEquals(listOf("value", "placeholder"), app["Field"]) // forwardRef((props: FieldProps, ref) …)
  }

  fun testTreeRowsOpenTheDeclarationAndKeepTheUsage() {
    val root = graphOutline(graph("App.tsx", "<div>", GraphDirection.DESCENDANTS, 1), GraphDirection.DESCENDANTS, 1)!!
    fun file(location: SourceLocation?) = location?.fileUrl?.substringAfterLast('/')
    fun text(file: String, location: SourceLocation) =
      myFixture.configureFromTempProjectFile(file).text.substring(location.startOffset, location.endOffset)
    assertEquals("App.tsx" to "App", file(root.primaryTarget) to text("App.tsx", root.primaryTarget!!))
    val rows = root.children.single().children.associateBy { it.label }
    val button = rows.getValue("Button  (label)")
    assertEquals("Button.tsx" to "Button", file(button.primaryTarget) to text("Button.tsx", button.declaration!!))
    assertEquals("App.tsx" to "Button", file(button.usage) to text("App.tsx", button.usage!!))
    val btn = rows.getValue("Btn → Button  (label, onClick)")
    assertEquals(button.declaration, btn.declaration)
    assertEquals("App.tsx" to "Btn", file(btn.usage) to text("App.tsx", btn.usage!!))
    val missing = rows.getValue("Missing (unresolved)")
    assertNull(missing.declaration)
    assertEquals("App.tsx" to "Missing", file(missing.primaryTarget) to text("App.tsx", missing.primaryTarget!!))
  }

  fun testGraphLayoutOfTheFixture() {
    val layout = layoutGraph(graph("App.tsx", "<div>", GraphDirection.DESCENDANTS, 3), GraphDirection.DESCENDANTS, 3) { text, _ -> text.length * 7 }
    val names = layout.nodes.map { it.label }
    assertEquals(names.distinct(), names)
    fun parentsOf(child: String) = layout.edges.filter { e -> layout.nodes.single { it.key == e.to }.label == child }
      .map { e -> layout.nodes.single { it.key == e.from }.label }.sorted()
    assertEquals(listOf("Button", "Fancy"), parentsOf("Icon")) // diamond: App → Button/Fancy → Icon
    val buttonEdge = layout.edges.single { e -> layout.nodes.single { it.key == e.to }.label == "Button" }
    assertEquals("label, onClick ×2", buttonEdge.label) // <Button label> and <Btn label onClick>
    assertEquals(listOf("label", "onClick"), layout.nodes.single { it.label == "Button" }.declaredProps)
    assertEquals(
      mapOf("Missing" to LayoutNode.Kind.UNRESOLVED, "LibButton" to LayoutNode.Kind.LIBRARY),
      layout.nodes.filter { it.node == null }.associate { it.label to it.kind },
    )
    assertTrue(layout.edges.single { e -> layout.nodes.single { it.key == e.from }.label == "B" }.back) // B → A closes the cycle
    val labels = layout.edges.mapNotNull { it.labelBounds }
    assertEquals(layout.edges.count { it.label.isNotEmpty() }, labels.size)
    labels.forEachIndexed { i, label ->
      labels.drop(i + 1).forEach { assertFalse("label $label overlaps label $it", label.intersects(it)) }
      layout.nodes.forEach { assertFalse("label $label overlaps box ${it.label}", label.intersects(it.bounds)) }
      layout.edges.forEach { e -> assertFalse("label $label covers an arrowhead at ${e.points.last()}", label.contains(e.points.last())) }
    }
  }

  /** Paints fixture graphs headless and keeps the pictures in build/ for a human to look at. */
  fun testCanvasPaintsTheFixtureGraph() {
    paint(graph("App.tsx", "<div>", GraphDirection.DESCENDANTS, 3), GraphDirection.DESCENDANTS, 3, "build/graph-preview.png")
    paint(graph("Icon.tsx", "<span>", GraphDirection.BOTH, 3), GraphDirection.BOTH, 3, "build/graph-preview-both.png")
  }

  private fun paint(snapshot: GraphSnapshot, direction: GraphDirection, depth: Int, png: String) {
    val canvas = GraphCanvas {}
    canvas.show(snapshot, direction, depth)
    canvas.size = canvas.preferredSize
    assertTrue(canvas.width > 150 && canvas.height > 150)
    val image = BufferedImage(canvas.width * 2, canvas.height * 2, BufferedImage.TYPE_INT_RGB)
    image.createGraphics().apply { scale(2.0, 2.0); canvas.paint(this); dispose() }
    val colors = (0 until image.width step 3).flatMap { x -> (0 until image.height step 3).map { y -> image.getRGB(x, y) } }.toSet()
    assertTrue("only ${colors.size} colors painted", colors.size > 20)
    ImageIO.write(image, "png", File(png))
  }

  fun testCaretSelectsTheEnclosingComponent() {
    assertEquals("Button", focusName("Button.tsx", "<Icon glyph"))
    assertEquals("Button", focusName("Button.tsx", "Button({ label"))
    assertEquals("Fancy", focusName("Wrapped.tsx", "<Icon glyph"))
    assertEquals("Field", focusName("Wrapped.tsx", "<input"))
    assertEquals("Toolbar", focusName("Toolbar.tsx", "<Button"))
    assertNull(focusName("Button.tsx", "import"))
    assertEquals(GraphResultState.UNSUPPORTED_FOCUS, graph("Button.tsx", "import", GraphDirection.BOTH, 3).state)
  }
}
