package dev.intellijreacttree.frontend

import com.intellij.openapi.editor.Editor
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.project.Project
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextField
import com.intellij.ui.treeStructure.Tree
import java.awt.BorderLayout
import javax.swing.DefaultComboBoxModel
import javax.swing.JButton
import javax.swing.JComboBox
import javax.swing.JPanel
import javax.swing.JSpinner
import javax.swing.SpinnerNumberModel
import javax.swing.tree.DefaultMutableTreeNode
import javax.swing.tree.DefaultTreeModel

/** Accessible native fallback. A graph canvas can be layered in without changing its controller contract. */
class ReactGraphPanel(private val project: Project) : JPanel(BorderLayout()) {
  private val status = JBLabel("Place the caret in a JSX/TSX file, then refresh.")
  private val direction = JComboBox(DefaultComboBoxModel(arrayOf("Both", "Ancestors", "Descendants")))
  private val depth = JSpinner(SpinnerNumberModel(3, 1, 20, 1))
  private val search = JBTextField().apply { emptyText.text = "Filter occurrences" }
  private val root = DefaultMutableTreeNode("React Component Graph")
  private val tree = Tree(DefaultTreeModel(root)).apply { isRootVisible = true }

  init {
    val controls = JPanel().apply {
      add(JBLabel("Direction:")); add(direction); add(JBLabel("Depth:")); add(depth); add(search)
      add(JButton("Refresh").apply { addActionListener { refresh(null) } })
    }
    add(controls, BorderLayout.NORTH); add(JBScrollPane(tree), BorderLayout.CENTER); add(status, BorderLayout.SOUTH)
  }

  fun refresh(editor: Editor?) {
    if (DumbService.isDumb(project)) { status.text = "Indexing: graph analysis will be available when smart mode resumes."; return }
    val active = editor ?: com.intellij.openapi.fileEditor.FileEditorManager.getInstance(project).selectedTextEditor
    if (active == null) { status.text = "No active editor."; return }
    val file = FileDocumentManager.getInstance().getFile(active.document)
    if (file == null || file.extension !in setOf("jsx", "tsx", "js", "ts")) { status.text = "Open a JSX or TSX source file to analyze it."; return }
    // This view deliberately never claims runtime truth: only syntactic JSX candidates are shown until PSI resolution completes.
    val tags = Regex("<([A-Z][A-Za-z0-9_$]*)\\b([^>]*)>").findAll(active.document.text).toList()
    root.removeAllChildren()
    val focus = DefaultMutableTreeNode(file.name + " — JSX candidates")
    val filter = search.text.trim()
    tags.filter { filter.isBlank() || it.groupValues[1].contains(filter, true) }.forEach { match ->
      val props = Regex("([A-Za-z_$][\\w$-]*)\\s*=").findAll(match.groupValues[2]).map { it.groupValues[1] }.joinToString()
      focus.add(DefaultMutableTreeNode("${match.groupValues[1]}${if (props.isBlank()) "" else "  props: $props"} — unresolved until PSI resolution"))
    }
    root.add(focus); (tree.model as DefaultTreeModel).reload(); tree.expandRow(0)
    status.text = "${tags.size} JSX component candidate(s). Static analysis; not a runtime React tree."
  }
}
