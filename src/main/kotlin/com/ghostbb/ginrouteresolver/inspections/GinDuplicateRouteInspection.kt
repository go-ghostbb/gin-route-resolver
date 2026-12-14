package com.ghostbb.ginrouteresolver.inspections

import com.ghostbb.ginrouteresolver.GinBundle
import com.ghostbb.ginrouteresolver.analysis.GinRouteConflicts
import com.ghostbb.ginrouteresolver.analysis.GinRouteService
import com.ghostbb.ginrouteresolver.licensing.GinLicense
import com.goide.psi.GoFile
import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.LocalInspectionTool
import com.intellij.codeInspection.LocalQuickFix
import com.intellij.codeInspection.ProblemDescriptor
import com.intellij.codeInspection.ProblemHighlightType
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile

/**
 * 重複 / 衝突的路由（Pro 功能）：gin 啟動時會 panic 的註冊，在編輯器中直接標出來。
 *
 *     v1.GET("/users", list)
 *     v1.GET("/users", list2)      ← GET /api/v1/users is already registered at routes.go:12
 *
 * 規則見 [GinRouteConflicts]。分析結果來自 [GinRouteService] 的快取，與其他功能共用。
 */
class GinDuplicateRouteInspection : LocalInspectionTool() {

    override fun checkFile(file: PsiFile, manager: InspectionManager, isOnTheFly: Boolean): Array<ProblemDescriptor>? {
        if (file !is GoFile || !GinLicense.isPro()) return null
        val vf = file.virtualFile ?: return null
        val index = GinRouteService.getInstance(file.project).getIndex()
        if (index.conflicts.isEmpty()) return null

        val problems = ArrayList<ProblemDescriptor>()
        val reported = HashSet<PsiElement>() // 同一行產生多條衝突路由時只標一次
        for (route in index.routesIn(vf)) {
            val conflict = index.conflicts[route]?.firstOrNull() ?: continue
            val anchor = route.pathArgument?.element ?: route.registration.element ?: continue
            if (anchor.containingFile != file || !reported.add(anchor)) continue

            val message = when (conflict.kind) {
                GinRouteConflicts.Kind.DUPLICATE ->
                    GinBundle.message("inspection.duplicate.message", route.method, route.path, conflict.other.location)
                GinRouteConflicts.Kind.WILDCARD ->
                    GinBundle.message("inspection.wildcard.message", route.method, route.path, conflict.other.path, conflict.other.location)
            }
            problems += manager.createProblemDescriptor(
                anchor, message, isOnTheFly, LocalQuickFix.EMPTY_ARRAY, ProblemHighlightType.WARNING,
            )
        }
        return problems.toTypedArray()
    }
}
