package dev.intellijreacttree.shared

/** Boundary for local or split-mode transport. Platform PSI objects never cross it. */
interface GraphRpc {
  suspend fun requestGraph(query: GraphQuery): GraphSnapshot
  suspend fun navigate(location: SourceLocation): Boolean
}
