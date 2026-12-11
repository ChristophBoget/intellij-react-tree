package dev.intellijreacttree.shared

import kotlinx.serialization.Serializable

@Serializable data class SourceLocation(val fileUrl: String, val startOffset: Int, val endOffset: Int)
@Serializable data class ComponentId(val fileUrl: String, val declarationOffset: Int, val symbolName: String)
@Serializable enum class ComponentClassification { FUNCTION, CLASS, UNKNOWN, EXTERNAL }
@Serializable enum class ResolutionStatus { RESOLVED, UNRESOLVED, DYNAMIC, EXTERNAL }
@Serializable enum class GraphDirection { ANCESTORS, DESCENDANTS, BOTH }
@Serializable enum class GraphResultState { COMPLETE, PARTIAL, INDEXING, CANCELED, UNSUPPORTED_FOCUS, UNRESOLVED_REFERENCE, ANALYSIS_FAILURE }
/** A component. [propNames] are the props it declares (accepts); compare [ComponentEdge.propNames]. */
@Serializable data class GraphNode(
  val id: ComponentId,
  val displayName: String,
  val declaration: SourceLocation,
  val classification: ComponentClassification = ComponentClassification.UNKNOWN,
  val status: ResolutionStatus = ResolutionStatus.RESOLVED,
  val propNames: List<String> = emptyList(),
)
/** One JSX occurrence of a child inside a parent. [propNames] are the props passed at this usage. */
@Serializable data class ComponentEdge(
  val occurrenceId: String,
  val parentId: ComponentId,
  val childId: ComponentId? = null,
  val usage: SourceLocation,
  val usageName: String,
  val propNames: List<String> = emptyList(),
  val status: ResolutionStatus,
  val isCycle: Boolean = false,
)
@Serializable data class GraphWarning(val code: String, val message: String, val location: SourceLocation? = null)
@Serializable data class GraphQuery(
  val focus: ComponentId,
  val direction: GraphDirection = GraphDirection.BOTH,
  val maxDepth: Int = 3,
  val maxNodes: Int = 250,
  val maxEdges: Int = 500,
  val includeExternal: Boolean = false,
)
@Serializable data class GraphSnapshot(
  val schemaVersion: Int = GraphProtocolVersion.CURRENT,
  val state: GraphResultState,
  val focus: ComponentId? = null,
  val nodes: List<GraphNode> = emptyList(),
  val edges: List<ComponentEdge> = emptyList(),
  val warnings: List<GraphWarning> = emptyList(),
  val truncated: Boolean = false,
)
