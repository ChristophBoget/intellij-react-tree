package dev.intellijreacttree.frontend

import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.content.ContentFactory

class ReactGraphToolWindowFactory : ToolWindowFactory, DumbAware {
  override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
    val panel = ReactGraphPanel(project)
    val content = ContentFactory.getInstance().createContent(panel, "Graph", false)
    content.setDisposer(panel)
    toolWindow.contentManager.addContent(content)
    panel.refresh(null)
  }

  override fun shouldBeAvailable(project: Project) = true
}
