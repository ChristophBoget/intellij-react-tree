package dev.intellijreacttree.frontend

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.wm.ToolWindowManager

class ShowReactComponentGraphAction : AnAction("Show React Component Graph") {
  override fun actionPerformed(event: AnActionEvent) {
    val project = event.project ?: return
    val window = ToolWindowManager.getInstance(project).getToolWindow("React Component Graph") ?: return
    window.show { (window.contentManager.selectedContent?.component as? ReactGraphPanel)?.refresh(event.getData(CommonDataKeys.EDITOR)) }
  }
}
