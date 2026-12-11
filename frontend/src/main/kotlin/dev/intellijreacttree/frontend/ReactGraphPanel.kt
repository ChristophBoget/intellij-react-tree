package dev.intellijreacttree.frontend

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.event.CaretEvent
import com.intellij.openapi.editor.event.CaretListener
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.FileEditorManagerEvent
import com.intellij.openapi.fileEditor.FileEditorManagerListener
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.JBPopupMenu
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.util.PsiModificationTracker
import com.intellij.ui.ColoredTreeCellRenderer
import com.intellij.ui.DocumentAdapter
import com.intellij.ui.DoubleClickListener
import com.intellij.ui.PopupHandler
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTabbedPane
import com.intellij.ui.components.JBTextField
import com.intellij.ui.treeStructure.Tree
import com.intellij.util.Alarm
import com.intellij.util.concurrency.AppExecutorUtil
import com.intellij.util.ui.WrapLayout
import dev.intellijreacttree.shared.ComponentId
import dev.intellijreacttree.shared.GraphDirection
import dev.intellijreacttree.shared.GraphNode
import dev.intellijreacttree.shared.GraphResultState
import dev.intellijreacttree.shared.GraphSnapshot
import dev.intellijreacttree.shared.ResolutionStatus
import dev.intellijreacttree.shared.SourceLocation
import java.awt.Component
import java.awt.BorderLayout
import java.awt.FlowLayout
import java.awt.event.KeyAdapter
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import javax.swing.JButton
import javax.swing.JComboBox
import javax.swing.JMenuItem
import javax.swing.JPanel
import javax.swing.JSpinner
import javax.swing.JTree
import javax.swing.SpinnerNumberModel
import javax.swing.event.DocumentEvent
import javax.swing.tree.DefaultMutableTreeNode
import javax.swing.tree.DefaultTreeModel

/**
 * Tool window content: resolves the component at the caret off the EDT and shows what it renders and what renders it,
 * as a graph and as a tree. Both tabs draw the same snapshot.
 */
class ReactGraphPanel(private val project: Project) : JPanel(BorderLayout()), Disposable {
  private enum class DirectionChoice(val label: String, val direction: GraphDirection) {
    BOTH("Both", GraphDirection.BOTH), RENDERS("Renders", GraphDirection.DESCENDANTS), RENDERED_BY("Rendered by", GraphDirection.ANCESTORS);
    override fun toString() = label
  }

  private val status = JBLabel("Place the caret inside a React component.")
  private val direction = JComboBox(DirectionChoice.entries.toTypedArray())
  private val depth = JSpinner(SpinnerNumberModel(3, 1, 20, 1))
  private val search = JBTextField().apply { emptyText.text = "Filter components" }
  private val hideDynamic = JBCheckBox("Hide dynamic").apply {
    toolTipText = "Hide tags that render a variable or expression rather than a known component"
  }
  /** Waits for typing to pause before recomputing the graph after a code change. */
  private val codeChanged = Alarm(Alarm.ThreadToUse.SWING_THREAD, this)
  private val tree = Tree(DefaultTreeModel(DefaultMutableTreeNode())).apply { isRootVisible = true; cellRenderer = Renderer() }
  private val canvas = GraphCanvas(::navigate)
  private val back = JButton("Back").apply { isEnabled = false; addActionListener { goBack() } }
  /** Components the graph has centered on, oldest first; the last is the one shown now. */
  private val history = ArrayDeque<GraphNode>()
  private val zoom = JButton("100%").apply { toolTipText = "Actual size (0)"; addActionListener { canvas.actualSize() } }

  /** Last rendered result, kept so the filter can re-lay it out without re-running PSI analysis. */
  private var shown: Pair<GraphSnapshot, Pair<GraphDirection, Int>>? = null
  @Volatile private var shownFocus: ComponentId? = null
  /** Where the panel last put the caret; while it stays there, caret and editor events keep the current graph. */
  private var navigatedTo: SourceLocation? = null

  init {
    val controls = JPanel(WrapLayout(FlowLayout.LEFT)).apply {
      add(back); add(JBLabel("Direction:")); add(direction); add(JBLabel("Depth:")); add(depth); add(search); add(hideDynamic)
      add(JButton("−").apply { toolTipText = "Zoom out (-)"; addActionListener { canvas.zoomOut() } })
      add(zoom)
      add(JButton("+").apply { toolTipText = "Zoom in (+)"; addActionListener { canvas.zoomIn() } })
      add(JButton("Fit").apply { toolTipText = "Shrink the graph to fit the view"; addActionListener { canvas.fit() } })
    }
    val tabs = JBTabbedPane().apply {
      addTab("Graph", JBScrollPane(canvas))
      addTab("Tree", JBScrollPane(tree))
      selectedIndex = 0
    }
    canvas.onZoom = { zoom.text = "$it%" }
    add(controls, BorderLayout.NORTH); add(tabs, BorderLayout.CENTER); add(status, BorderLayout.SOUTH)
    direction.addActionListener { refresh(null) }
    depth.addChangeListener { refresh(null) }
    hideDynamic.addActionListener { redraw() }
    search.document.addDocumentListener(object : DocumentAdapter() {
      override fun textChanged(e: DocumentEvent) { renderTree(); canvas.highlight(search.text.trim()) }
    })
    object : DoubleClickListener() {
      override fun onDoubleClick(event: MouseEvent): Boolean = navigate(selectedRow()?.primaryTarget)
    }.installOn(tree)
    tree.addKeyListener(object : KeyAdapter() {
      override fun keyPressed(e: KeyEvent) { if (e.keyCode == KeyEvent.VK_ENTER && navigate(selectedRow()?.primaryTarget)) e.consume() }
    })
    tree.addMouseListener(object : PopupHandler() {
      override fun invokePopup(component: Component, x: Int, y: Int) {
        tree.getPathForLocation(x, y)?.let(tree::setSelectionPath)
        val row = selectedRow() ?: return
        JBPopupMenu().apply {
          add(JMenuItem("Go to Declaration").apply { isEnabled = row.declaration != null; addActionListener { navigate(row.declaration) } })
          add(JMenuItem("Go to Usage").apply { isEnabled = row.usage != null; addActionListener { navigate(row.usage) } })
        }.show(component, x, y)
      }
    })
    EditorFactory.getInstance().eventMulticaster.addCaretListener(object : CaretListener {
      override fun caretPositionChanged(event: CaretEvent) {
        if (event.editor.project == project && !atNavigationTarget(event.editor)) refresh(event.editor, onlyIfFocusMoved = true)
      }
    }, this)
    val bus = project.messageBus.connect(this)
    bus.subscribe(PsiModificationTracker.TOPIC, PsiModificationTracker.Listener {
      codeChanged.cancelAllRequests()
      codeChanged.addRequest({ if (isShowing) refresh(null) }, CODE_CHANGE_DELAY_MS)
    })
    bus.subscribe(FileEditorManagerListener.FILE_EDITOR_MANAGER, object : FileEditorManagerListener {
      override fun selectionChanged(event: FileEditorManagerEvent) {
        if (!atNavigationTarget(FileEditorManager.getInstance(project).selectedTextEditor)) refresh(null)
      }
    })
  }

  /** Recomputes the graph for the caret in [editor] (or the selected editor). Call on the EDT. */
  fun refresh(editor: Editor?, onlyIfFocusMoved: Boolean = false) {
    val active = editor ?: FileEditorManager.getInstance(project).selectedTextEditor
      ?: return showStatus("Open a JSX or TSX file and place the caret inside a React component.")
    val document = active.document
    val offset = active.caretModel.offset
    val query = (direction.selectedItem as DirectionChoice).direction to (depth.value as Int)
    if (DumbService.isDumb(project)) showStatus("Indexing: the graph will appear when indexing finishes.")
    ReadAction.nonBlocking<GraphSnapshot?> {
      val file = PsiDocumentManager.getInstance(project).getPsiFile(document) ?: return@nonBlocking null
      if (onlyIfFocusMoved && PsiComponentGraph(project).focusAt(file, offset) == shownFocus) return@nonBlocking null
      snapshotAt(project, file, offset, query.first, query.second)
    }
      .inSmartMode(project)
      .withDocumentsCommitted(project)
      .expireWith(this)
      // Separate keys: a caret-move check must not cancel a pending Direction/Depth/Refresh recomputation.
      .coalesceBy(this, onlyIfFocusMoved)
      .finishOnUiThread(ModalityState.any()) { snapshot -> if (snapshot != null) show(snapshot, query) }
      .submit(AppExecutorUtil.getAppExecutorService())
  }

  private fun show(snapshot: GraphSnapshot, query: Pair<GraphDirection, Int>) {
    shown = snapshot to query
    shownFocus = snapshot.focus
    snapshot.nodes.firstOrNull { it.id == snapshot.focus }?.let(::remember)
    redraw()
  }

  private fun remember(focus: GraphNode) {
    if (history.lastOrNull()?.id != focus.id) history.addLast(focus)
    while (history.size > MAX_HISTORY) history.removeFirst()
    back.isEnabled = history.size > 1
    back.toolTipText = history.getOrNull(history.size - 2)?.let { "Back to ${it.displayName}" }
  }

  /** Opens the previously shown component in the editor; the graph follows the caret there. */
  private fun goBack() {
    if (history.size < 2) return
    history.removeLast()
    val previous = history.last()
    val file = VirtualFileManager.getInstance().findFileByUrl(previous.declaration.fileUrl) ?: return
    navigatedTo = null
    OpenFileDescriptor(project, file, previous.declaration.startOffset).navigate(true)
    refresh(null)
  }

  /** Draws the last result in both tabs, after the Hide dynamic filter. */
  private fun redraw() {
    val (all, query) = shown ?: return
    val snapshot = visible(all)
    canvas.emptyText = if (snapshot.focus == null) "Place the caret inside a React component." else "Nothing to draw."
    canvas.show(snapshot, query.first, query.second)
    canvas.highlight(search.text.trim())
    renderTree()
    showStatus(statusText(snapshot))
  }

  private fun visible(snapshot: GraphSnapshot) =
    if (hideDynamic.isSelected) snapshot.copy(edges = snapshot.edges.filter { it.status != ResolutionStatus.DYNAMIC }) else snapshot

  private fun renderTree() {
    val (all, query) = shown ?: return
    val snapshot = visible(all)
    val outline = graphOutline(snapshot, query.first, query.second)?.let { filtered(it, search.text.trim()) ?: it.copy(children = emptyList()) }
    val root = outline?.let(::toTreeNode) ?: DefaultMutableTreeNode("No React component at the caret")
    tree.model = DefaultTreeModel(root)
    var row = 0
    while (row < tree.rowCount) tree.expandRow(row++)
  }

  private fun filtered(row: OutlineRow, filter: String): OutlineRow? {
    if (filter.isEmpty() || row.kind != OutlineRow.Kind.GROUP && row.kind != OutlineRow.Kind.FOCUS && row.label.contains(filter, ignoreCase = true)) return row
    val children = row.children.mapNotNull { filtered(it, filter) }
    return if (children.isEmpty() && row.kind != OutlineRow.Kind.FOCUS) null else row.copy(children = children)
  }

  private fun toTreeNode(row: OutlineRow): DefaultMutableTreeNode =
    DefaultMutableTreeNode(row).apply { row.children.forEach { add(toTreeNode(it)) } }

  private fun statusText(snapshot: GraphSnapshot): String {
    val warnings = snapshot.warnings.joinToString(" ") { it.message }
    return when (snapshot.state) {
      GraphResultState.UNSUPPORTED_FOCUS -> "Place the caret inside a React component."
      else -> "${snapshot.nodes.size} component(s), ${snapshot.edges.size} usage(s). ${snapshot.state.name.lowercase().replaceFirstChar(Char::uppercase)}. $warnings".trim()
    }
  }

  private fun showStatus(text: String) { status.text = text }

  private fun selectedRow() = (tree.lastSelectedPathComponent as? DefaultMutableTreeNode)?.userObject as? OutlineRow

  private fun atNavigationTarget(editor: Editor?): Boolean {
    val target = navigatedTo ?: return false
    return editor != null && editor.virtualFile?.url == target.fileUrl && editor.caretModel.offset == target.startOffset
  }

  private fun navigate(target: SourceLocation?): Boolean {
    if (target == null) return false
    val file = VirtualFileManager.getInstance().findFileByUrl(target.fileUrl) ?: return false
    navigatedTo = target
    OpenFileDescriptor(project, file, target.startOffset).navigate(true)
    return true
  }

  override fun dispose() = Unit

  private companion object {
    const val CODE_CHANGE_DELAY_MS = 500
    const val MAX_HISTORY = 50
  }

  private class Renderer : ColoredTreeCellRenderer() {
    override fun customizeCellRenderer(tree: JTree, value: Any?, selected: Boolean, expanded: Boolean, leaf: Boolean, row: Int, hasFocus: Boolean) {
      val outline = (value as? DefaultMutableTreeNode)?.userObject as? OutlineRow ?: return Unit.also { append(value.toString()) }
      val attributes = when (outline.kind) {
        OutlineRow.Kind.FOCUS, OutlineRow.Kind.GROUP -> SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES
        OutlineRow.Kind.COMPONENT -> SimpleTextAttributes.REGULAR_ATTRIBUTES
        OutlineRow.Kind.CYCLE, OutlineRow.Kind.DYNAMIC -> SimpleTextAttributes.GRAYED_ITALIC_ATTRIBUTES
        OutlineRow.Kind.UNRESOLVED -> SimpleTextAttributes.ERROR_ATTRIBUTES
        OutlineRow.Kind.LIBRARY, OutlineRow.Kind.TRUNCATED -> SimpleTextAttributes.GRAYED_ATTRIBUTES
      }
      append(outline.label, attributes)
    }
  }
}
