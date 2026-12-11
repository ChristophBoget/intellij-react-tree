package dev.intellijreacttree.frontend

import dev.intellijreacttree.shared.*
import java.awt.Dimension
import java.awt.Point
import java.awt.Rectangle

/** A box. [node] is null for a synthetic leaf: an unresolved, library or dynamic usage, which has no declaration. */
data class LayoutNode(
  val key: String,
  val node: GraphNode?,
  val label: String,
  val kind: Kind,
  val declaredProps: List<String>,
  /** Where clicking the box navigates: the declaration, or for a synthetic leaf the usage. */
  val target: SourceLocation?,
  val layer: Int,
  val x: Int,
  val y: Int,
  val width: Int,
  val height: Int,
) {
  enum class Kind { FOCUS, COMPONENT, UNRESOLVED, LIBRARY, DYNAMIC }

  val bounds: Rectangle get() = Rectangle(x, y, width, height)

  /** The prop lines the box shows: the first few declared props, then "+N more". */
  val propLines: List<String> get() = propLines(declaredProps)
}

/** Every usage of [to] inside [from], drawn as one arrow. [back] arrows close a cycle and are routed around the side. */
data class LayoutEdge(
  val from: String,
  val to: String,
  val edges: List<ComponentEdge>,
  val back: Boolean,
  val points: List<Point>,
  /** The union of the props passed at these usages, with "×N" for repeated usages; empty when there is nothing to say. */
  val label: String,
  val labelBounds: Rectangle?,
)

data class GraphLayout(val nodes: List<LayoutNode>, val edges: List<LayoutEdge>, val width: Int, val height: Int)

/**
 * Lays [snapshot] out top to bottom: ancestors above the focus, descendants below, each component once.
 *
 * A component's layer starts at its shortest distance from the focus (within [maxDepth]), then moves away from the
 * focus until every edge that is not part of a cycle points down; cycle edges that still point up or sideways are
 * back edges. Edges spanning several layers pass through waypoints so they never cross a box. [measure] gives a
 * text's width in the canvas font; [lineHeight] its line height.
 */
fun layoutGraph(
  snapshot: GraphSnapshot,
  direction: GraphDirection,
  maxDepth: Int,
  lineHeight: Int = 16,
  measure: (text: String, bold: Boolean) -> Int,
): GraphLayout {
  val focus = snapshot.focus ?: return EMPTY
  val nodes = snapshot.nodes.associateBy { it.id }
  if (focus !in nodes) return EMPTY
  val resolved = snapshot.edges.filter { it.parentId in nodes && it.childId in nodes }
  val layerOf = componentLayers(focus, resolved, direction, maxDepth)

  // Boxes: placed components, then one synthetic leaf per (parent, usage name, status).
  val boxes = LinkedHashMap<String, Box>()
  for ((id, layer) in layerOf) {
    val node = nodes.getValue(id)
    val kind = if (id == focus) LayoutNode.Kind.FOCUS else LayoutNode.Kind.COMPONENT
    boxes[keyOf(id)] = Box(keyOf(id), node, node.displayName, kind, node.propNames, node.declaration, layer)
  }
  val groups = LinkedHashMap<Pair<String, String>, MutableList<ComponentEdge>>()
  for (edge in snapshot.edges.sortedWith(compareBy({ it.usage.fileUrl }, { it.usage.startOffset }))) {
    val parentLayer = layerOf[edge.parentId] ?: continue
    val child = edge.childId
    val childKey = when {
      child != null -> if (child in layerOf) keyOf(child) else continue
      else -> "${keyOf(edge.parentId)}>${edge.usageName}:${edge.status}".also { key ->
        boxes.getOrPut(key) { Box(key, null, edge.usageName, syntheticKind(edge.status), emptyList(), edge.usage, parentLayer + 1) }
      }
    }
    groups.getOrPut(keyOf(edge.parentId) to childKey) { mutableListOf() } += edge
  }
  for (box in boxes.values) {
    val textWidth = (listOf(measure(box.label, true)) + propLines(box.props).map { measure(it, false) }).max()
    box.width = maxOf(MIN_BOX_WIDTH, textWidth + 2 * PAD_X)
    box.height = 2 * PAD_Y + lineHeight * (1 + propLines(box.props).size) + if (box.props.isEmpty()) 0 else PROPS_GAP
  }

  // Rows: boxes plus one waypoint per intermediate layer of a long forward edge.
  val rows = sortedMapOf<Int, MutableList<Slot>>()
  boxes.values.sortedWith(compareBy({ it.label }, { it.key })).forEach { rows.getOrPut(it.layer) { mutableListOf() } += it }
  val routes = groups.map { (ends, edges) ->
    val (from, to) = boxes.getValue(ends.first) to boxes.getValue(ends.second)
    val back = to.layer <= from.layer
    val waypoints = if (back) emptyList() else (from.layer + 1 until to.layer).map { layer ->
      Waypoint(layer).also { rows.getOrPut(layer) { mutableListOf() } += it }
    }
    Route(from, to, edges, back, waypoints)
  }
  val segments = routes.filterNot { it.back }.flatMap { route -> (listOf(route.from) + route.waypoints + route.to).zipWithNext() }
  val above = segments.groupBy({ it.second }, { it.first })
  val below = segments.groupBy({ it.first }, { it.second })
  orderRows(rows, above, below)

  // Coordinates: the focus row packed, every other row under (or over) its neighbors nearer the focus.
  rows[0]?.let { placeRow(it, emptyMap()) }
  rows.keys.filter { it > 0 }.forEach { placeRow(rows.getValue(it), above) }
  rows.keys.filter { it < 0 }.sortedDescending().forEach { placeRow(rows.getValue(it), below) }
  val shift = MARGIN - (rows.values.flatten().minOfOrNull { it.x } ?: 0)
  rows.values.flatten().forEach { it.x += shift }
  val rowTop = HashMap<Int, Int>()
  val rowHeight = HashMap<Int, Int>()
  var y = MARGIN
  for ((layer, row) in rows) {
    rowTop[layer] = y
    rowHeight[layer] = row.filterIsInstance<Box>().maxOfOrNull { it.height } ?: lineHeight
    row.forEach { it.y = y }
    y += rowHeight.getValue(layer) + V_GAP
  }
  val contentBottom = y - V_GAP

  // Arrows first, then labels, which avoid boxes, earlier labels and, where they can, other arrows.
  // Ports: a box's arrows leave along its bottom and arrive along its top, spread out in the order of the other end.
  val forward = routes.filterNot { it.back }
  val exitX = HashMap<Route, Int>()
  val entryX = HashMap<Route, Int>()
  forward.groupBy { it.from }.forEach { (box, out) ->
    out.sortedBy { (it.waypoints.firstOrNull() ?: it.to).centerX }.forEachIndexed { i, r -> exitX[r] = box.x + box.width * (i + 1) / (out.size + 1) }
  }
  forward.groupBy { it.to }.forEach { (box, into) ->
    into.sortedBy { (it.waypoints.lastOrNull() ?: it.from).centerX }.forEachIndexed { i, r -> entryX[r] = box.x + box.width * (i + 1) / (into.size + 1) }
  }
  var backEdges = 0
  val paths = routes.map { route ->
    val (from, to) = route.from to route.to
    if (!route.back) {
      buildList {
        add(Point(exitX.getValue(route), from.y + from.height))
        for (w in route.waypoints) { add(Point(w.centerX, rowTop.getValue(w.layer))); add(Point(w.centerX, rowTop.getValue(w.layer) + rowHeight.getValue(w.layer))) }
        add(Point(entryX.getValue(route), to.y))
      }
    } else {
      backRoute(from, to, boxes.values, backEdges++)
    }
  }
  val arrowheads = paths.map { val end = it.last(); Rectangle(end.x - ARROWHEAD, end.y - ARROWHEAD, 2 * ARROWHEAD, 2 * ARROWHEAD) }
  val obstacles = (boxes.values.map { Rectangle(it.x, it.y, it.width, it.height) } + arrowheads).toMutableList()
  val edges = routes.mapIndexed { i, route ->
    val points = paths[i]
    val label = edgeLabel(route.edges, measure)
    val labelBounds = label.takeIf(String::isNotEmpty)?.let { text ->
      val size = Dimension(measure(text, false) + 2 * LABEL_PAD, lineHeight)
      val otherArrows = paths.filterIndexed { j, _ -> j != i }.flatMap { it.zipWithNext() }
      placeLabel(labelCandidates(points, route.back, size), obstacles, otherArrows).also { obstacles += it }
    }
    LayoutEdge(route.from.key, route.to.key, route.edges, route.back, points, label, labelBounds)
  }

  // A left-side loop may reach past the margin: shift everything right so nothing is drawn at negative x.
  val left = minOf(boxes.values.minOf { it.x }, edges.minOfOrNull { e -> minOf(e.points.minOf { it.x }, e.labelBounds?.x ?: Int.MAX_VALUE) } ?: Int.MAX_VALUE)
  val dx = maxOf(0, MARGIN - left)
  boxes.values.forEach { it.x += dx }
  edges.forEach { e -> e.points.forEach { it.translate(dx, 0) }; e.labelBounds?.translate(dx, 0) }
  val right = maxOf(boxes.values.maxOf { it.x + it.width }, edges.maxOfOrNull { e -> maxOf(e.points.maxOf { it.x }, e.labelBounds?.let { it.x + it.width } ?: 0) } ?: 0)

  val layoutNodes = boxes.values.map { LayoutNode(it.key, it.node, it.label, it.kind, it.props, it.target, it.layer, it.x, it.y, it.width, it.height) }
  return GraphLayout(layoutNodes, edges, right + MARGIN, contentBottom + MARGIN)
}

/**
 * A cycle-closing edge as a short loop beside its two boxes: out of [from]'s side, along a vertical lane just outside
 * both boxes, into [to]'s side. The lane moves outward only past boxes it would cross. Of the left and right loops the
 * one crossing fewer boxes, then the shorter one, wins; ties go left.
 */
private fun backRoute(from: Box, to: Box, boxes: Collection<Box>, index: Int): List<Point> {
  val others = boxes.filter { it !== from && it !== to }
  val fromY = from.y + from.height * 2 / 3
  val toY = to.y + to.height / 3
  val step = BACK_OFFSET + 4 * index
  fun loop(onLeft: Boolean): List<Point> {
    val (top, bottom) = minOf(fromY, toY) to maxOf(fromY, toY)
    var lane = if (onLeft) minOf(from.x, to.x) - step else maxOf(from.x + from.width, to.x + to.width) + step
    while (true) {
      val blocking = others.filter { it.y < bottom && it.y + it.height > top && lane > it.x - LANE_CLEARANCE && lane < it.x + it.width + LANE_CLEARANCE }
      if (blocking.isEmpty()) break
      lane = if (onLeft) blocking.minOf { it.x } - step else blocking.maxOf { it.x + it.width } + step
    }
    val fromX = if (onLeft) from.x else from.x + from.width
    val toX = if (onLeft) to.x else to.x + to.width
    return listOf(Point(fromX, fromY), Point(lane, fromY), Point(lane, toY), Point(toX, toY))
  }
  fun crossings(points: List<Point>) = others.count { box ->
    val r = Rectangle(box.x, box.y, box.width, box.height)
    points.zipWithNext().any { (a, b) -> r.intersectsLine(a.x.toDouble(), a.y.toDouble(), b.x.toDouble(), b.y.toDouble()) }
  }
  fun length(points: List<Point>) = points.zipWithNext().sumOf { (a, b) -> kotlin.math.abs(a.x - b.x) + kotlin.math.abs(a.y - b.y) }
  return listOf(loop(onLeft = true), loop(onLeft = false)).minWith(compareBy({ crossings(it) }, { length(it) }))
}

/**
 * Where a label of [size] may go, best first: on a forward edge's last segment near the child end, where fanned
 * arrows have diverged, centered on the line or beside it; on a back edge, beside its lane on the outer side.
 */
private fun labelCandidates(points: List<Point>, back: Boolean, size: Dimension): List<Rectangle> {
  if (back) {
    val (a, b) = points[1] to points[2]
    val outside = if (a.x <= points[0].x) a.x - LABEL_GAP - size.width else a.x + LABEL_GAP
    return listOf(0.5, 0.3, 0.7, 0.1, 0.9).map { t -> Rectangle(outside, (a.y + (b.y - a.y) * t).toInt() - size.height / 2, size.width, size.height) }
  }
  val (a, b) = points[points.size - 2] to points.last()
  return listOf(0.75, 0.8, 0.7, 0.85, 0.9, 0.65, 0.6, 0.95, 0.55, 0.5, 0.45, 0.4, 0.35).flatMap { t ->
    val x = (a.x + (b.x - a.x) * t).toInt()
    val y = (a.y + (b.y - a.y) * t).toInt() - size.height / 2
    listOf(x - size.width / 2, x + LABEL_GAP, x - LABEL_GAP - size.width).map { Rectangle(it, y, size.width, size.height) }
  }
}

/** Of the candidates clear of [obstacles] (boxes, arrowheads, earlier labels), the first crossing the fewest [arrows]. */
private fun placeLabel(candidates: List<Rectangle>, obstacles: List<Rectangle>, arrows: List<Pair<Point, Point>>): Rectangle {
  fun crossings(c: Rectangle) = arrows.count { (a, b) -> c.intersectsLine(a.x.toDouble(), a.y.toDouble(), b.x.toDouble(), b.y.toDouble()) }
  return candidates.filter { c -> obstacles.none { it.intersects(c) } }.minByOrNull(::crossings) ?: candidates.first()
}

/** The [LayoutNode.key] of a resolved component's box. */
fun keyOf(id: ComponentId) = "${id.fileUrl}#${id.declarationOffset}#${id.symbolName}"

private fun propLines(props: List<String>): List<String> =
  if (props.size <= MAX_PROP_LINES) props else props.take(MAX_PROP_LINES - 1) + "+${props.size - MAX_PROP_LINES + 1} more"

/** Placed components and their layers: descendants at positive layers, ancestors at negative ones. */
private fun componentLayers(focus: ComponentId, edges: List<ComponentEdge>, direction: GraphDirection, maxDepth: Int): Map<ComponentId, Int> {
  val children = edges.groupBy({ it.parentId }, { it.childId!! })
  val parents = edges.groupBy({ it.childId!! }, { it.parentId })
  val layer = LinkedHashMap<ComponentId, Int>()
  if (direction != GraphDirection.DESCENDANTS) distances(focus, maxDepth, parents).forEach { (id, d) -> layer[id] = -d }
  if (direction != GraphDirection.ANCESTORS) distances(focus, maxDepth, children).forEach { (id, d) -> layer[id] = d }
  // Push components away from the focus until every edge outside a cycle points down. Those edges form a DAG,
  // so this settles within one pass per component.
  val straight = edges.filter { !it.isCycle && it.parentId in layer && it.childId in layer }
  for (pass in 0..layer.size) {
    var moved = false
    for (edge in straight) {
      val childId = edge.childId!!
      val parent = layer.getValue(edge.parentId)
      val child = layer.getValue(childId)
      if (child > parent) continue
      if (child > 0) layer[childId] = parent + 1 else layer[edge.parentId] = child - 1
      moved = true
    }
    if (!moved) break
  }
  return layer
}

private fun distances(from: ComponentId, maxDepth: Int, next: Map<ComponentId, List<ComponentId>>): Map<ComponentId, Int> {
  val distance = linkedMapOf(from to 0)
  val queue = ArrayDeque(listOf(from))
  while (queue.isNotEmpty()) {
    val current = queue.removeFirst()
    val d = distance.getValue(current)
    if (d >= maxDepth) continue
    for (n in next[current].orEmpty()) if (distance.putIfAbsent(n, d + 1) == null) queue += n
  }
  return distance
}

private fun syntheticKind(status: ResolutionStatus) = when (status) {
  ResolutionStatus.EXTERNAL -> LayoutNode.Kind.LIBRARY
  ResolutionStatus.DYNAMIC -> LayoutNode.Kind.DYNAMIC
  else -> LayoutNode.Kind.UNRESOLVED
}

/** A few barycenter sweeps, down then up, to reduce crossings; ties keep the current (name) order. */
private fun orderRows(rows: Map<Int, MutableList<Slot>>, above: Map<Slot, List<Slot>>, below: Map<Slot, List<Slot>>) {
  val position = HashMap<Slot, Int>()
  fun sortRow(row: MutableList<Slot>, neighbors: Map<Slot, List<Slot>>) {
    rows.values.forEach { r -> r.forEachIndexed { i, slot -> position[slot] = i } }
    val center = row.associateWith { slot -> neighbors[slot]?.map { position.getValue(it) }?.average() ?: position.getValue(slot).toDouble() }
    row.sortWith(compareBy({ center.getValue(it) }, { position.getValue(it) }))
  }
  repeat(SWEEPS) {
    rows.values.drop(1).forEach { sortRow(it, above) }
    rows.values.reversed().drop(1).forEach { sortRow(it, below) }
  }
}

/**
 * Sets x for [row], in order, as close as the gaps allow to centering each slot on its [neighbors]: one pass pushing
 * right, one pushing left, averaged. Both passes keep the gaps, so their average does too.
 */
private fun placeRow(row: List<Slot>, neighbors: Map<Slot, List<Slot>>) {
  val wanted = row.map { slot -> neighbors[slot]?.map { it.centerX }?.average()?.let { (it - slot.width / 2.0).toInt() } }
  val right = IntArray(row.size)
  row.indices.forEach { i ->
    val min = if (i == 0) Int.MIN_VALUE else right[i - 1] + row[i - 1].width + H_GAP
    right[i] = maxOf(wanted[i] ?: min.coerceAtLeast(0), min)
  }
  val left = IntArray(row.size)
  row.indices.reversed().forEach { i ->
    val max = if (i == row.lastIndex) Int.MAX_VALUE else left[i + 1] - H_GAP - row[i].width
    left[i] = minOf(wanted[i] ?: right[i], max)
  }
  row.forEachIndexed { i, slot -> slot.x = (right[i] + left[i]) / 2 }
}

private fun edgeLabel(edges: List<ComponentEdge>, measure: (String, Boolean) -> Int): String {
  val props = edges.flatMap { it.propNames }.distinct().joinToString(", ")
  val count = if (edges.size > 1) "×${edges.size}" else ""
  var text = listOf(props, count).filter(String::isNotEmpty).joinToString(" ")
  while (measure(text, false) > MAX_LABEL_WIDTH && props.isNotEmpty() && text.length > 1) text = text.dropLast(2) + "…"
  return text
}

private sealed class Slot(val layer: Int) {
  var x = 0
  var y = 0
  abstract val width: Int
  val centerX get() = x + width / 2
}

private class Box(
  val key: String, val node: GraphNode?, val label: String, val kind: LayoutNode.Kind,
  val props: List<String>, val target: SourceLocation?, layer: Int,
) : Slot(layer) {
  override var width = 0
  var height = 0
}

private class Waypoint(layer: Int) : Slot(layer) { override val width = WAYPOINT_WIDTH }

private class Route(val from: Box, val to: Box, val edges: List<ComponentEdge>, val back: Boolean, val waypoints: List<Waypoint>)

private val EMPTY = GraphLayout(emptyList(), emptyList(), 0, 0)
private const val MAX_PROP_LINES = 6
internal const val PAD_X = 10
internal const val PAD_Y = 6
internal const val PROPS_GAP = 4
private const val MIN_BOX_WIDTH = 72
private const val H_GAP = 28
private const val V_GAP = 80
private const val MARGIN = 20
private const val LANE_CLEARANCE = 6
private const val LABEL_GAP = 4
private const val ARROWHEAD = 10
private const val BACK_OFFSET = 10
private const val WAYPOINT_WIDTH = 16
private const val LABEL_PAD = 4
private const val MAX_LABEL_WIDTH = 200
private const val SWEEPS = 4
