package dev.intellijreacttree.shared

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class GraphDtosTest {
  @Test fun `snapshot protocol round trips`() {
    val id = ComponentId("file:///src/App.tsx", 10, "App")
    val snapshot = GraphSnapshot(state = GraphResultState.COMPLETE, focus = id, nodes = listOf(GraphNode(id, "App", SourceLocation(id.fileUrl, 10, 13))))
    assertEquals(snapshot, Json.decodeFromString<GraphSnapshot>(Json.encodeToString(snapshot)))
  }
}
