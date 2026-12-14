package com.ghostbb.ginrouteresolver.ui

import com.ghostbb.ginrouteresolver.GinBundle
import com.ghostbb.ginrouteresolver.analysis.GinMiddlewareTargets
import com.ghostbb.ginrouteresolver.analysis.GinRoute
import com.ghostbb.ginrouteresolver.licensing.GinLicense
import com.goide.psi.GoExpression
import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import com.intellij.psi.SmartPsiElementPointer
import com.intellij.ui.PopupHandler
import com.intellij.ui.ColoredListCellRenderer
import com.intellij.ui.ScrollPaneFactory
import com.intellij.ui.SimpleColoredComponent
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.components.JBList
import com.intellij.util.concurrency.AppExecutorUtil
import com.intellij.util.ui.JBUI
import java.awt.BorderLayout
import java.awt.event.KeyAdapter
import java.awt.event.KeyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.DefaultListModel
import javax.swing.JList
import javax.swing.JPanel

/**
 * Gin Routes 右側的詳細面板：選取路由的 middleware 依執行順序一行一個，最後是 handler。
 *
 *     GET /api/v1/users/:id
 *      1  gin.Logger()
 *      2  gin.Recovery()
 *      3  auth()             ← 雙擊（或 Enter）跳到定義 func auth()；右鍵可跳到註冊處 r.Use(auth())
 *      ▸  h.GetUser          ← 雙擊跳到 handler
 *
 * middleware 列表是 Pro 功能：沒有授權時改成一行 Pro 提示（雙擊顯示訂閱資訊），handler 照常顯示。
 */
internal class GinRouteDetailsPanel(private val project: Project) : JPanel(BorderLayout()) {

    /** 清單中的一行：middleware（index 從 1 開始）或最後的 handler。 */
    private sealed interface Row {
        data class Middleware(val index: Int, val name: String, val source: SmartPsiElementPointer<GoExpression>?) : Row
        data class Handler(val route: GinRoute) : Row
        /** 沒有 Pro 授權時取代 middleware 清單的提示列。 */
        data object ProLocked : Row
    }

    private val header = SimpleColoredComponent().apply { border = JBUI.Borders.empty(6, 8) }
    private val listModel = DefaultListModel<Row>()
    private val list = JBList(listModel)
    private var route: GinRoute? = null

    init {
        list.cellRenderer = RowRenderer()
        list.emptyText.text = GinBundle.message("details.empty")
        list.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                if (e.clickCount == 2 && e.button == MouseEvent.BUTTON1) openSelected()
            }
        })
        list.addKeyListener(object : KeyAdapter() {
            override fun keyPressed(e: KeyEvent) {
                if (e.keyCode == KeyEvent.VK_ENTER) {
                    openSelected()
                    e.consume()
                }
            }
        })
        GinUi.selectOnRightClick(list) // 右鍵作用在游標底下那一列
        PopupHandler.installPopupMenu(
            list,
            DefaultActionGroup(GoToDefinitionAction(), GoToRegistrationAction()),
            "GinRouteDetailsPopup",
        )
        add(header, BorderLayout.NORTH)
        add(ScrollPaneFactory.createScrollPane(list, true), BorderLayout.CENTER)
        showRoute(null)
    }

    /** 顯示某條路由；null 表示沒有選取。 */
    fun showRoute(route: GinRoute?) {
        this.route = route
        header.clear()
        listModel.clear()
        if (route == null) {
            header.append(GinBundle.message("details.title"), SimpleTextAttributes.GRAYED_BOLD_ATTRIBUTES)
            list.emptyText.text = GinBundle.message("details.empty")
            return
        }
        header.append(route.method + " ", SimpleTextAttributes(SimpleTextAttributes.STYLE_BOLD, GinUi.methodColor(route.method)))
        header.append(route.path, SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES)

        if (GinLicense.isPro()) {
            route.middlewares.forEachIndexed { i, name ->
                listModel.addElement(Row.Middleware(i + 1, name, route.middlewareSources.getOrNull(i)))
            }
        } else {
            listModel.addElement(Row.ProLocked)
        }
        listModel.addElement(Row.Handler(route)) // handler 不是 Pro 功能，一律顯示
    }

    /** 雙擊 / Enter：middleware 跳到定義，handler 跳到 handler。 */
    private fun openSelected() {
        when (val row = list.selectedValue) {
            is Row.Middleware -> goToDefinition(row)
            is Row.Handler -> GinUi.navigate(project, row.route.handler)
            Row.ProLocked -> GinLicense.requirePro(project, GinBundle.message("feature.middleware"))
            null -> Unit
        }
    }

    /** 解析定義需要 read action，在背景算好再回 UI 執行緒跳轉。 */
    private fun goToDefinition(row: Row.Middleware) {
        ReadAction.nonBlocking<PsiElement?> {
            row.source?.element?.let { GinMiddlewareTargets.definition(row.name, it) }
        }
            .finishOnUiThread(ModalityState.defaultModalityState()) { GinUi.navigate(project, it) }
            .submit(AppExecutorUtil.getAppExecutorService())
    }

    /** 需要選取一個 middleware 才能用的右鍵動作。 */
    private abstract inner class MiddlewareAction(text: String, icon: javax.swing.Icon) : DumbAwareAction(text, null, icon) {
        override fun getActionUpdateThread() = ActionUpdateThread.EDT
        override fun update(e: AnActionEvent) {
            e.presentation.isEnabled = (list.selectedValue as? Row.Middleware)?.source != null
        }
        protected val selected: Row.Middleware? get() = list.selectedValue as? Row.Middleware
    }

    private inner class GoToDefinitionAction : MiddlewareAction(GinBundle.message("details.goto.definition"), AllIcons.Nodes.Function) {
        override fun actionPerformed(e: AnActionEvent) {
            selected?.let { goToDefinition(it) }
        }
    }

    /** 跳到加入這個 middleware 的地方，例如 `r.Use(auth())`、`Group("/x", auth())`、`gin.Default()`。 */
    private inner class GoToRegistrationAction : MiddlewareAction(GinBundle.message("details.goto.registration"), AllIcons.Actions.EditSource) {
        override fun actionPerformed(e: AnActionEvent) {
            GinUi.navigate(project, selected?.source)
        }
    }

    private class RowRenderer : ColoredListCellRenderer<Row>() {
        override fun customizeCellRenderer(list: JList<out Row>, value: Row?, index: Int, selected: Boolean, hasFocus: Boolean) {
            when (value) {
                is Row.Middleware -> {
                    icon = AllIcons.Nodes.Function
                    append("%2d  ".format(value.index), SimpleTextAttributes.GRAYED_ATTRIBUTES)
                    append(value.name)
                }
                is Row.Handler -> {
                    icon = AllIcons.Actions.Execute
                    append(" ▸  ", SimpleTextAttributes.GRAYED_ATTRIBUTES)
                    append(value.route.handlerText, SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES)
                    append("  " + GinBundle.message("details.handler"), SimpleTextAttributes.GRAYED_SMALL_ATTRIBUTES)
                }
                Row.ProLocked -> {
                    icon = AllIcons.Nodes.Plugin
                    append(GinBundle.message("details.pro"), SimpleTextAttributes.GRAYED_ATTRIBUTES)
                    append("  " + GinBundle.message("details.pro.hint"), SimpleTextAttributes.GRAYED_SMALL_ATTRIBUTES)
                }
                null -> Unit
            }
        }
    }
}
