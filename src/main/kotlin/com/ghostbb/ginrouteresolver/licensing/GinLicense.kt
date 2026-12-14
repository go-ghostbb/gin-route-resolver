package com.ghostbb.ginrouteresolver.licensing

import com.ghostbb.ginrouteresolver.GinBundle
import com.intellij.ide.BrowserUtil
import com.intellij.notification.NotificationAction
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.project.Project
import com.intellij.ui.LicensingFacade

/**
 * Pro 功能（訂閱制）的授權判斷。
 *
 * Pro 功能：
 *   - 依 swag 註解產生 .http 請求
 *   - 重複 / 衝突路由檢查
 *   - 每條路由的完整 middleware 清單
 *
 * 運作方式：
 *   - plugin.xml 沒有 `<product-descriptor>`（尚未在 Marketplace 申請付費）→ 所有功能開放
 *   - 加上 `<product-descriptor code="..." optional="true" .../>` 之後（freemium），
 *     向 Marketplace 授權系統（[LicensingFacade]）確認使用者有沒有授權
 *
 * 注意：正式收費前，應依 JetBrains 官方範例驗證授權戳記（confirmation stamp）的簽章，
 * 目前只檢查戳記的種類，見 [hasValidStamp]。
 */
object GinLicense {
    private const val NOTIFICATION_GROUP = "Gin Route Resolver"
    private const val SIMULATE_FREE_PROPERTY = "gin.simulate.free"
    private const val MARKETPLACE_URL = "https://plugins.jetbrains.com/search?search=Gin%20Route%20Resolver"

    /**
     * 付費外掛的 product code，必須與 plugin.xml 的 `<product-descriptor code="...">` 一致
     * （JetBrains 官方範例也是寫死在程式碼裡）。null 表示還不是付費外掛，所有功能開放。
     */
    private val productCode: String? = null

    /** 能不能使用 Pro 功能。 */
    fun isPro(): Boolean {
        // 開發用：模擬「沒有授權」，預覽免費版的畫面（./gradlew runIde -PginSimulateFree=true）。
        // 只能關閉功能、不能開啟，所以不會成為繞過授權的方法。
        if (java.lang.Boolean.getBoolean(SIMULATE_FREE_PROPERTY)) return false
        val code = productCode ?: return true // 還不是付費外掛：全部開放
        val stamp = LicensingFacade.getInstance()?.getConfirmationStamp(code) ?: return false
        return hasValidStamp(stamp)
    }

    /**
     * 戳記開頭代表授權來源：key（授權碼）、stamp（帳號授權 / 授權伺服器）、eval（試用）。
     * TODO 正式收費前：依 JetBrains 官方範例（CheckLicense）驗證戳記簽章，避免被偽造。
     */
    private fun hasValidStamp(stamp: String): Boolean =
        stamp.startsWith("key:") || stamp.startsWith("stamp:") || stamp.startsWith("eval:")

    /** Pro 功能的選單文字：沒有授權時加上「(Pro)」，讓使用者點擊前就知道需要訂閱。 */
    fun label(text: String): String = if (isPro()) text else GinBundle.message("pro.label", text)

    /**
     * 給 Pro 功能的入口使用：有授權回傳 true；沒有就顯示「需要訂閱」通知並回傳 false。
     *
     * @param feature 功能名稱（顯示在通知裡）
     */
    fun requirePro(project: Project?, feature: String): Boolean {
        if (isPro()) return true
        NotificationGroupManager.getInstance().getNotificationGroup(NOTIFICATION_GROUP)
            .createNotification(
                GinBundle.message("pro.required.title"),
                GinBundle.message("pro.required.content", feature),
                NotificationType.INFORMATION,
            )
            .addAction(NotificationAction.createSimpleExpiring(GinBundle.message("pro.required.action")) {
                BrowserUtil.browse(MARKETPLACE_URL)
            })
            .notify(project)
        return false
    }
}
