package com.ghostbb.ginrouteresolver.ui

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Computable
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.psi.SmartPsiElementPointer
import com.intellij.ui.JBColor

/**
 * 各個介面（工具視窗、Endpoints、行尾提示選單）共用的小工具，
 * 集中在這裡避免每個地方各寫一份。
 */
object GinUi {

    /**
     * 每種 HTTP method 的顯示顏色。
     * JBColor(亮色主題顏色, 暗色主題顏色)：IDE 會依目前主題自動挑選。
     */
    fun methodColor(method: String): JBColor = when (method) {
        "GET" -> JBColor(0x2E7D32, 0x6AAB73)
        "POST" -> JBColor(0x1565C0, 0x56A8F5)
        "PUT" -> JBColor(0xE65100, 0xE0A458)
        "PATCH" -> JBColor(0x6A1B9A, 0xB189F5)
        "DELETE" -> JBColor(0xC62828, 0xF75464)
        else -> JBColor(0x546E7A, 0x9DA0A8)
    }

    /**
     * 開啟檔案並把游標移到指定的程式碼元素上。
     *
     * 參數是 SmartPsiElementPointer（「聰明指標」）而不是元素本身：
     * 程式碼被編輯後，舊的元素物件可能已失效，聰明指標會自動追到新位置；
     * 若該段程式碼已被刪除，`pointer.element` 會是 null，這時就什麼都不做。
     */
    fun navigate(project: Project, pointer: SmartPsiElementPointer<out PsiElement>?) {
        if (pointer == null) return
        open(project, readAction { pointer.element?.let(::location) })
    }

    /** 同上，直接給元素（例如背景解析出的定義）。 */
    fun navigate(project: Project, element: PsiElement?) {
        if (element == null) return
        open(project, readAction { location(element) })
    }

    // 讀 PSI（檔案、位置）必須在 read action 中；UI 執行緒也不例外。開檔跳轉則要在 read action 之外做。
    private fun location(element: PsiElement): Pair<VirtualFile, Int>? {
        if (!element.isValid) return null
        val file = element.containingFile?.virtualFile ?: return null
        return file to element.textOffset
    }

    private fun open(project: Project, location: Pair<VirtualFile, Int>?) {
        val (file, offset) = location ?: return
        OpenFileDescriptor(project, file, offset).navigate(true)
    }

    private fun <T> readAction(compute: () -> T): T =
        ApplicationManager.getApplication().runReadAction(Computable { compute() })
}
