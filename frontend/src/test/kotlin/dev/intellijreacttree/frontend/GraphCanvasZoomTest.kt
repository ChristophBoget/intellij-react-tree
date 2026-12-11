package dev.intellijreacttree.frontend

import com.intellij.ui.components.Magnificator
import dev.intellijreacttree.shared.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Point
import java.awt.event.InputEvent
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import javax.swing.JViewport

class GraphCanvasZoomTest {
  private fun id(name: String) = ComponentId("file:///$name.tsx", 0, name)

  /** App renders [count] children: far wider than the 300×200 view. */
  private fun wideGraph(count: Int = 12): GraphSnapshot {
    val names = listOf("App") + (1..count).map { "SomeFairlyLongComponentName$it" }
    val nodes = names.map { GraphNode(id(it), it, SourceLocation(id(it).fileUrl, 0, 1), ComponentClassification.FUNCTION) }
    val edges = names.drop(1).mapIndexed { i, child ->
      ComponentEdge("e$i", id("App"), id(child), SourceLocation("file:///App.tsx", i, i + 1), child, emptyList(), ResolutionStatus.RESOLVED, false)
    }
    return GraphSnapshot(state = GraphResultState.COMPLETE, focus = id("App"), nodes = nodes, edges = edges)
  }

  private fun canvasInView(graph: GraphSnapshot = wideGraph()): Pair<GraphCanvas, JViewport> {
    val canvas = GraphCanvas {}
    val viewport = JViewport().apply { view = canvas; setSize(300, 200) }
    canvas.show(graph, GraphDirection.DESCENDANTS, 3)
    viewport.validate()
    return canvas to viewport
  }

  private fun wheel(canvas: GraphCanvas, modifiers: Int, rotation: Int) = canvas.dispatchEvent(
    MouseWheelEvent(canvas, MouseEvent.MOUSE_WHEEL, 0, modifiers, 100, 100, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, rotation),
  )

  @Test fun aLargeGraphOpensAtReadableSizeNotShrunkToFit() {
    val (canvas, _) = canvasInView()
    assertEquals(100, canvas.zoomPercent)
    assertTrue(canvas.preferredSize.width > 300)
  }

  @Test fun cmdOrCtrlWheelZoomsInAndOut() {
    val (canvas, _) = canvasInView()
    val heard = mutableListOf<Int>()
    canvas.onZoom = { heard += it }
    for (modifier in listOf(InputEvent.META_DOWN_MASK, InputEvent.CTRL_DOWN_MASK)) {
      canvas.actualSize()
      wheel(canvas, modifier, -1)
      assertTrue("zoomed in to ${canvas.zoomPercent}", canvas.zoomPercent > 100)
      wheel(canvas, modifier, 1); wheel(canvas, modifier, 1)
      assertTrue("zoomed out to ${canvas.zoomPercent}", canvas.zoomPercent < 100)
    }
    assertEquals(canvas.zoomPercent, heard.last())
  }

  @Test fun plainWheelScrollsWithoutZooming() {
    val (canvas, _) = canvasInView()
    wheel(canvas, 0, -3)
    assertEquals(100, canvas.zoomPercent)
  }

  @Test fun buttonsZoomAndResetToActualSize() {
    val (canvas, _) = canvasInView()
    canvas.zoomIn()
    assertTrue(canvas.zoomPercent > 100)
    canvas.zoomOut(); canvas.zoomOut()
    assertTrue(canvas.zoomPercent < 100)
    canvas.actualSize()
    assertEquals(100, canvas.zoomPercent)
  }

  @Test fun fitShrinksALargeGraphIntoTheView() {
    val (canvas, _) = canvasInView(wideGraph(4))
    canvas.fit()
    assertTrue("fit at ${canvas.zoomPercent}%", canvas.zoomPercent < 100)
    assertTrue("fit size ${canvas.preferredSize}", canvas.preferredSize.width <= 300 && canvas.preferredSize.height <= 200)
  }

  @Test fun zoomIsKeptWhenTheGraphChanges() {
    val (canvas, _) = canvasInView()
    canvas.zoomIn(); canvas.zoomIn()
    val zoom = canvas.zoomPercent
    canvas.show(wideGraph(5), GraphDirection.DESCENDANTS, 3)
    assertEquals(zoom, canvas.zoomPercent)
  }

  @Test fun trackpadPinchZoomsAroundThePinchPoint() {
    val (canvas, viewport) = canvasInView()
    val magnificator = canvas.getClientProperty(Magnificator.CLIENT_PROPERTY_KEY) as Magnificator
    val at = Point(viewport.viewPosition.x + 150, viewport.viewPosition.y + 100)
    val moved = magnificator.magnify(2.0, at)
    assertEquals(200, canvas.zoomPercent)
    assertTrue("pinch point moved from $at to $moved", moved.x > at.x && moved.y > at.y)
  }
}
