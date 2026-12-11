package dev.intellijreacttree.frontend

import com.intellij.openapi.util.text.StringUtil
import com.intellij.ui.JBColor
import com.intellij.ui.components.Magnificator
import com.intellij.util.ui.JBUI
import dev.intellijreacttree.shared.GraphDirection
import dev.intellijreacttree.shared.GraphSnapshot
import dev.intellijreacttree.shared.SourceLocation
import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Cursor
import java.awt.Dimension
import java.awt.Font
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.Point
import java.awt.Rectangle
import java.awt.RenderingHints
import java.awt.event.ActionEvent
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import javax.swing.AbstractAction
import javax.swing.JComponent
import javax.swing.JViewport
import javax.swing.KeyStroke
import javax.swing.Scrollable
import javax.swing.SwingConstants
import javax.swing.SwingUtilities
import javax.swing.ToolTipManager
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Paints a [GraphLayout] as boxes and arrows. Click a box to open its declaration, an arrow or its label to open the
 * usage. Pinch or Ctrl/Cmd + wheel zooms, + / - / 0 zoom from the keyboard, dragging pans, arrow keys move the
 * selection and Enter opens it. The zoom is kept when the graph changes.
 */
class GraphCanvas(private val navigate: (SourceLocation) -> Unit) : JComponent(), Scrollable {
  private var layout: GraphLayout? = null
  private var scale = 1.0
  private var centerPending = false
  private var filter = ""
  private var selected: LayoutNode? = null
  private var hovered: Any? = null
  private var panFrom: Point? = null
  /** Hears every zoom change, as a whole percentage. */
  var onZoom: (Int) -> Unit = {}
  val zoomPercent: Int get() = (scale * 100).roundToInt()
  var emptyText = "Place the caret inside a React component."
    set(value) { field = value; repaint() }

  init {
    font = JBUI.Fonts.label()
    isFocusable = true
    isOpaque = true
    ToolTipManager.sharedInstance().registerComponent(this)
    val mouse = object : MouseAdapter() {
      override fun mousePressed(e: MouseEvent) { requestFocusInWindow(); panFrom = e.locationOnScreen }
      override fun mouseReleased(e: MouseEvent) { panFrom = null }
      override fun mouseDragged(e: MouseEvent) = pan(e)
      override fun mouseMoved(e: MouseEvent) = hover(e.point)
      override fun mouseExited(e: MouseEvent) = hover(null)
      override fun mouseClicked(e: MouseEvent) { if (SwingUtilities.isLeftMouseButton(e)) click(e.point) }
      override fun mouseWheelMoved(e: MouseWheelEvent) = wheel(e)
    }
    addMouseListener(mouse); addMouseMotionListener(mouse); addMouseWheelListener(mouse)
    addComponentListener(object : ComponentAdapter() { override fun componentResized(e: ComponentEvent) { if (centerPending) centerOnSelection() } })
    putClientProperty(Magnificator.CLIENT_PROPERTY_KEY, Magnificator { factor, at -> setScale(scale * factor, at) })
    bind(KeyStroke.getKeyStroke(KeyEvent.VK_LEFT, 0), "left") { moveSelection(-1, 0) }
    bind(KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT, 0), "right") { moveSelection(1, 0) }
    bind(KeyStroke.getKeyStroke(KeyEvent.VK_UP, 0), "up") { moveSelection(0, -1) }
    bind(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), "down") { moveSelection(0, 1) }
    bind(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "open") { selected?.target?.let(navigate) }
    for (key in listOf(KeyEvent.VK_EQUALS, KeyEvent.VK_PLUS, KeyEvent.VK_ADD)) bind(KeyStroke.getKeyStroke(key, 0), "zoomIn$key") { zoomIn() }
    bind(KeyStroke.getKeyStroke(KeyEvent.VK_EQUALS, InputEvent.SHIFT_DOWN_MASK), "zoomInShift") { zoomIn() }
    for (key in listOf(KeyEvent.VK_MINUS, KeyEvent.VK_SUBTRACT)) bind(KeyStroke.getKeyStroke(key, 0), "zoomOut$key") { zoomOut() }
    bind(KeyStroke.getKeyStroke(KeyEvent.VK_0, 0), "actualSize") { actualSize() }
  }

  /** Lays [snapshot] out in this component's font, at the current zoom, centered on the focused component. */
  fun show(snapshot: GraphSnapshot, direction: GraphDirection, depth: Int) {
    val metrics = getFontMetrics(font)
    val bold = getFontMetrics(font.deriveFont(Font.BOLD))
    layout = layoutGraph(snapshot, direction, depth, metrics.height) { text, isBold -> (if (isBold) bold else metrics).stringWidth(text) }
    selected = layout?.nodes?.firstOrNull { it.kind == LayoutNode.Kind.FOCUS }
    hovered = null
    revalidate()
    parent?.validate()
    centerOnSelection()
    repaint()
  }

  /** Dims boxes whose name does not contain [text]; empty shows everything normally. */
  fun highlight(text: String) {
    filter = text
    repaint()
  }

  /** Scales the whole graph into the visible area, never above 100%. */
  fun fit() {
    val graph = layout ?: return
    val view = (parent as? JViewport)?.extentSize ?: return
    if (graph.width == 0 || graph.height == 0 || view.width <= 0 || view.height <= 0) return
    setScale(minOf(1.0, view.width.toDouble() / graph.width, view.height.toDouble() / graph.height), null)
  }

  fun zoomIn() { setScale(scale * ZOOM_STEP, null) }
  fun zoomOut() { setScale(scale / ZOOM_STEP, null) }
  fun actualSize() { setScale(1.0, null) }

  /**
   * Sets the zoom so the graph point under [anchor] (this component's coordinates; the middle of the visible area by
   * default) stays where it is on screen, and returns where that point now is in this component.
   */
  private fun setScale(value: Double, anchor: Point?): Point {
    val viewport = parent as? JViewport
    val at = anchor ?: viewport?.viewRect?.let { Point(it.centerX.toInt(), it.centerY.toInt()) } ?: Point(0, 0)
    val before = toLayout(at)
    scale = value.coerceIn(MIN_SCALE, MAX_SCALE)
    revalidate()
    if (viewport != null) {
      val extent = viewport.extentSize
      setSize(maxOf(preferredSize.width, extent.width), maxOf(preferredSize.height, extent.height))
    }
    val after = toView(before)
    if (viewport != null) {
      val position = viewport.viewPosition
      scrollTo(viewport, position.x + after.x - at.x, position.y + after.y - at.y)
    }
    repaint()
    onZoom(zoomPercent)
    return after
  }

  private fun wheel(e: MouseWheelEvent) {
    if (e.isControlDown || e.isMetaDown) { setScale(scale * ZOOM_STEP.pow(-e.preciseWheelRotation), e.point); e.consume() }
    else parent?.let { it.dispatchEvent(SwingUtilities.convertMouseEvent(this, e, it)) }
  }

  /** Scrolls so the selected box sits in the middle of the view, near the top; retried once the view has a size. */
  private fun centerOnSelection() {
    val viewport = parent as? JViewport
    val node = selected
    centerPending = viewport == null || viewport.extentSize.width <= 0 || viewport.extentSize.height <= 0
    if (viewport == null || node == null || centerPending) return
    val center = toView(Point(node.x + node.width / 2, node.y + node.height / 2))
    val extent = viewport.extentSize
    scrollTo(viewport, center.x - extent.width / 2, center.y - extent.height / 3)
  }

  private fun scrollTo(viewport: JViewport, x: Int, y: Int) {
    val extent = viewport.extentSize
    viewport.viewPosition = Point(x.coerceIn(0, maxOf(0, width - extent.width)), y.coerceIn(0, maxOf(0, height - extent.height)))
  }

  private fun pan(e: MouseEvent) {
    val from = panFrom ?: return
    val viewport = parent as? JViewport ?: return
    val to = e.locationOnScreen
    val position = viewport.viewPosition
    scrollTo(viewport, position.x - (to.x - from.x), position.y - (to.y - from.y))
    panFrom = to
  }

  private fun hover(point: Point?) {
    val target = point?.let(::hitAt)
    if (target != hovered) { hovered = target; repaint() }
    cursor = if (target != null) Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) else Cursor.getDefaultCursor()
  }

  private fun click(point: Point) = when (val target = hitAt(point)) {
    is LayoutNode -> { select(target); target.target?.let(navigate) }
    is LayoutEdge -> navigate(target.edges.first().usage)
    else -> Unit
  }

  /** The box under [point], else the arrow whose label or line is under it. */
  private fun hitAt(point: Point): Any? {
    val graph = layout ?: return null
    val p = toLayout(point)
    graph.nodes.lastOrNull { it.bounds.contains(p) }?.let { return it }
    graph.edges.firstOrNull { it.labelBounds?.contains(p) == true }?.let { return it }
    val tolerance = EDGE_HIT / scale
    return graph.edges.firstOrNull { edge -> edge.points.zipWithNext().any { (a, b) -> Line2D.ptSegDist(a.x.toDouble(), a.y.toDouble(), b.x.toDouble(), b.y.toDouble(), p.x.toDouble(), p.y.toDouble()) <= tolerance } }
  }

  private fun moveSelection(dx: Int, dy: Int) {
    val nodes = layout?.nodes?.sortedWith(compareBy({ it.layer }, { it.x })) ?: return
    val current = selected ?: return select(nodes.firstOrNull())
    val next = if (dy == 0) {
      nodes.getOrNull(nodes.indexOf(current) + dx)
    } else {
      val layers = nodes.map { it.layer }.distinct()
      val layer = layers.getOrNull(layers.indexOf(current.layer) + dy)
      nodes.filter { it.layer == layer }.minByOrNull { kotlin.math.abs(it.x + it.width / 2 - current.x - current.width / 2) }
    }
    if (next != null) select(next)
  }

  private fun select(node: LayoutNode?) {
    selected = node
    if (node != null) scrollRectToVisible(toView(node.bounds))
    repaint()
  }

  override fun getToolTipText(event: MouseEvent): String? = when (val target = hitAt(event.point)) {
    is LayoutNode -> nodeTooltip(target)
    is LayoutEdge -> edgeTooltip(target)
    else -> null
  }

  private fun nodeTooltip(node: LayoutNode): String {
    val name = "<b>${esc(node.label)}</b>"
    val origin = node.node?.let { fileName(it.declaration) } ?: node.target?.let { "used in ${fileName(it)}" }.orEmpty()
    val kind = when (node.kind) {
      LayoutNode.Kind.UNRESOLVED -> " (unresolved)"
      LayoutNode.Kind.LIBRARY -> " (library)"
      LayoutNode.Kind.DYNAMIC -> " (dynamic)"
      else -> ""
    }
    val props = when {
      node.node == null -> "Click to open the usage."
      node.declaredProps.isEmpty() -> "Declares no props.<br>Click to open the declaration."
      else -> "Declared props: ${esc(node.declaredProps.joinToString(", "))}<br>Click to open the declaration."
    }
    return "<html>$name$kind &mdash; ${esc(origin)}<br>$props</html>"
  }

  private fun edgeTooltip(edge: LayoutEdge): String {
    val nodes = layout?.nodes.orEmpty()
    val from = nodes.firstOrNull { it.key == edge.from }?.label.orEmpty()
    val to = nodes.firstOrNull { it.key == edge.to }?.label.orEmpty()
    val passed = edge.edges.flatMap { it.propNames }.distinct()
    val usages = edge.edges.map { it.usageName }.distinct().joinToString(", ")
    return buildString {
      append("<html><b>${esc(from)} &rarr; ${esc(to)}</b>")
      if (edge.back) append(" (cycle)")
      append("<br>Passed props: ").append(if (passed.isEmpty()) "none" else esc(passed.joinToString(", ")))
      append("<br>${edge.edges.size} usage(s) as ${esc(usages)} in ${esc(fileName(edge.edges.first().usage))}")
      append("<br>Click to open ").append(if (edge.edges.size > 1) "the first usage." else "the usage.").append("</html>")
    }
  }

  override fun paintComponent(g: Graphics) {
    val g2 = g.create() as Graphics2D
    try {
      g2.color = JBColor.PanelBackground
      g2.fillRect(0, 0, width, height)
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
      g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
      g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
      val graph = layout
      if (graph == null || graph.nodes.isEmpty()) return paintEmpty(g2)
      val origin = origin()
      g2.translate(origin.x, origin.y)
      g2.scale(scale, scale)
      val matches = graph.nodes.filter { matches(it) }.map { it.key }.toSet()
      graph.edges.forEach { paintEdge(g2, it, dim = filter.isNotEmpty() && it.from !in matches && it.to !in matches) }
      graph.nodes.forEach { paintNode(g2, it, dim = it.key !in matches) }
    } finally {
      g2.dispose()
    }
  }

  private fun paintEmpty(g: Graphics2D) {
    g.font = font
    g.color = Colors.SECONDARY_TEXT
    val width = g.fontMetrics.stringWidth(emptyText)
    g.drawString(emptyText, maxOf(8, (this.width - width) / 2), maxOf(g.fontMetrics.ascent + 8, height / 3))
  }

  private fun paintEdge(g: Graphics2D, edge: LayoutEdge, dim: Boolean) {
    val emphasized = hovered === edge
    g.composite = if (dim) DIMMED else AlphaComposite.SrcOver
    g.color = if (emphasized) Colors.ACCENT else Colors.EDGE
    g.stroke = if (edge.back) BasicStroke(1.3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 10f, floatArrayOf(5f, 4f), 0f)
    else BasicStroke(if (emphasized) 2f else 1.3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
    val path = Path2D.Double()
    edge.points.forEachIndexed { i, p -> if (i == 0) path.moveTo(p.x.toDouble(), p.y.toDouble()) else path.lineTo(p.x.toDouble(), p.y.toDouble()) }
    g.draw(path)
    val (a, b) = edge.points[edge.points.size - 2] to edge.points.last()
    val angle = atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble())
    val head = Path2D.Double().apply {
      moveTo(b.x.toDouble(), b.y.toDouble())
      lineTo(b.x - ARROW * cos(angle - 0.4), b.y - ARROW * sin(angle - 0.4))
      lineTo(b.x - ARROW * cos(angle + 0.4), b.y - ARROW * sin(angle + 0.4))
      closePath()
    }
    g.fill(head)
    val box = edge.labelBounds ?: return
    g.color = JBColor.PanelBackground
    g.fillRoundRect(box.x, box.y, box.width, box.height, 6, 6)
    g.color = if (emphasized) Colors.ACCENT else Colors.EDGE_LABEL
    g.font = font
    val metrics = g.fontMetrics
    g.drawString(edge.label, box.x + (box.width - metrics.stringWidth(edge.label)) / 2, box.y + (box.height - metrics.height) / 2 + metrics.ascent)
  }

  private fun paintNode(g: Graphics2D, node: LayoutNode, dim: Boolean) {
    g.composite = if (dim) DIMMED else AlphaComposite.SrcOver
    val synthetic = node.node == null
    g.color = when (node.kind) {
      LayoutNode.Kind.FOCUS -> Colors.FOCUS_FILL
      LayoutNode.Kind.COMPONENT -> Colors.BOX_FILL
      else -> Colors.SYNTHETIC_FILL
    }
    g.fillRoundRect(node.x, node.y, node.width, node.height, ARC, ARC)
    val emphasized = hovered === node || node.kind == LayoutNode.Kind.FOCUS
    g.color = when {
      node.kind == LayoutNode.Kind.UNRESOLVED -> Colors.ERROR
      emphasized -> Colors.ACCENT
      else -> Colors.BORDER
    }
    g.stroke = when {
      synthetic -> BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10f, floatArrayOf(3f, 3f), 0f)
      emphasized -> BasicStroke(2f)
      else -> BasicStroke(1f)
    }
    g.drawRoundRect(node.x, node.y, node.width, node.height, ARC, ARC)
    if (node === selected && hasFocus()) {
      g.color = Colors.ACCENT
      g.stroke = BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10f, floatArrayOf(2f, 2f), 0f)
      g.drawRoundRect(node.x - 4, node.y - 4, node.width + 8, node.height + 8, ARC + 4, ARC + 4)
    }

    val bold = font.deriveFont(Font.BOLD)
    g.font = bold
    val metrics = g.fontMetrics
    var baseline = node.y + PAD_Y + metrics.ascent
    g.color = when (node.kind) {
      LayoutNode.Kind.UNRESOLVED -> Colors.ERROR
      LayoutNode.Kind.LIBRARY, LayoutNode.Kind.DYNAMIC -> Colors.SECONDARY_TEXT
      else -> Colors.TEXT
    }
    g.drawString(node.label, node.x + PAD_X, baseline)
    val lines = node.propLines
    if (lines.isEmpty()) return
    val separator = node.y + PAD_Y + metrics.height + PROPS_GAP / 2
    g.color = Colors.BORDER
    g.stroke = BasicStroke(1f)
    g.drawLine(node.x + 1, separator, node.x + node.width - 1, separator)
    g.font = font
    g.color = Colors.SECONDARY_TEXT
    baseline += metrics.height + PROPS_GAP
    for (line in lines) { g.drawString(line, node.x + PAD_X, baseline); baseline += g.fontMetrics.height }
  }

  private fun matches(node: LayoutNode) = filter.isEmpty() || node.label.contains(filter, ignoreCase = true)

  /** Where layout (0, 0) is drawn: the graph is centered horizontally when narrower than the view. */
  private fun origin(): Point {
    val graph = layout ?: return Point(0, 0)
    return Point(maxOf(0, ((width - graph.width * scale) / 2).toInt()), 0)
  }

  private fun toLayout(p: Point): Point { val o = origin(); return Point(((p.x - o.x) / scale).toInt(), ((p.y - o.y) / scale).toInt()) }
  private fun toView(p: Point): Point { val o = origin(); return Point((p.x * scale).toInt() + o.x, (p.y * scale).toInt() + o.y) }
  private fun toView(r: Rectangle): Rectangle { val p = toView(r.location); return Rectangle(p.x - 8, p.y - 8, (r.width * scale).toInt() + 16, (r.height * scale).toInt() + 16) }

  override fun getPreferredSize(): Dimension {
    val graph = layout ?: return Dimension(0, 0)
    return Dimension(ceil(graph.width * scale).toInt(), ceil(graph.height * scale).toInt())
  }

  override fun getPreferredScrollableViewportSize(): Dimension = preferredSize
  override fun getScrollableUnitIncrement(visibleRect: Rectangle, orientation: Int, direction: Int) = JBUI.scale(16)
  override fun getScrollableBlockIncrement(visibleRect: Rectangle, orientation: Int, direction: Int) =
    if (orientation == SwingConstants.VERTICAL) visibleRect.height else visibleRect.width
  override fun getScrollableTracksViewportWidth() = (parent as? JViewport)?.let { it.width > preferredSize.width } ?: false
  override fun getScrollableTracksViewportHeight() = (parent as? JViewport)?.let { it.height > preferredSize.height } ?: false

  private fun bind(key: KeyStroke, name: String, action: () -> Unit) {
    getInputMap(WHEN_FOCUSED).put(key, name)
    actionMap.put(name, object : AbstractAction() { override fun actionPerformed(e: ActionEvent) = action() })
  }

  private object Colors {
    val TEXT: Color = JBColor(Color(0x1F1F1F), Color(0xDFE1E5))
    val SECONDARY_TEXT: Color = JBColor(Color(0x6C707E), Color(0x9DA0A8))
    val BORDER: Color = JBColor(Color(0xB4B8C0), Color(0x4E5157))
    val EDGE: Color = JBColor(Color(0x8C9099), Color(0x80848C))
    val EDGE_LABEL: Color = JBColor(Color(0x4F5563), Color(0xB0B3BA))
    val ACCENT: Color = JBColor(Color(0x3574F0), Color(0x548AF7))
    val ERROR: Color = JBColor(Color(0xDB3B4B), Color(0xE55765))
    val BOX_FILL: Color = JBColor(Color(0xFFFFFF), Color(0x2B2D30))
    val FOCUS_FILL: Color = JBColor(Color(0xE6EEFF), Color(0x25324D))
    val SYNTHETIC_FILL: Color = JBColor(Color(0xF4F4F6), Color(0x323438))
  }

  private companion object {
    const val MIN_SCALE = 0.2
    const val MAX_SCALE = 3.0
    const val ZOOM_STEP = 1.2
    const val EDGE_HIT = 4.0
    const val ARROW = 8.0
    const val ARC = 8
    val DIMMED: AlphaComposite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.25f)

    fun esc(text: String) = StringUtil.escapeXmlEntities(text)
    fun fileName(location: SourceLocation) = location.fileUrl.substringAfterLast('/')
  }
}
