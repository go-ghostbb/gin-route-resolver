package com.ghostbb.ginrouteresolver.licensing

import com.ghostbb.ginrouteresolver.GinBundle
import com.intellij.ide.BrowserUtil
import com.intellij.notification.NotificationAction
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionUiKind
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.actionSystem.Presentation
import com.intellij.openapi.actionSystem.ex.ActionUtil
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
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
 * 運作方式：plugin.xml 的 `<product-descriptor code="PGINROUTERESOLV" optional="true" .../>`（由 build.gradle.kts 產生）
 * 讓外掛成為 freemium；向 Marketplace 授權系統（[LicensingFacade]）確認使用者有沒有授權。
 *
 * 開發 / 測試時的模擬（正式環境無效）：
 *   - 單元測試：視為有授權
 *   - 沙盒 IDE（internal mode）+ `-Dgin.simulate.pro=true`：視為有授權（runIde 預設開啟，Marketplace 核准前拿不到授權）
 *   - `-Dgin.simulate.free=true`：視為沒有授權，預覽免費版（優先於上面兩項）
 *
 * 授權戳記（confirmation stamp）的簽章由 [GinLicenseVerifier] 依 JetBrains 官方範例驗證。
 */
object GinLicense {
    private const val NOTIFICATION_GROUP = "Gin Route Resolver"
    private const val SIMULATE_FREE_PROPERTY = "gin.simulate.free"
    private const val SIMULATE_PRO_PROPERTY = "gin.simulate.pro"
    private const val MARKETPLACE_URL = "https://plugins.jetbrains.com/search?search=Gin%20Route%20Resolver"

    /**
     * 付費外掛的 product code，必須與 gradle.properties 的 pluginProductCode（產生 `<product-descriptor code>`）一致。
     * JetBrains 官方範例也是寫死在程式碼裡。
     */
    private const val PRODUCT_CODE = "PGINROUTERESOLV"

    /** 能不能使用 Pro 功能。 */
    fun isPro(): Boolean {
        // 開發用：模擬「沒有授權」，預覽免費版的畫面（./gradlew runIde -PginSimulateFree=true）。
        // 只能關閉功能、不能開啟，所以不會成為繞過授權的方法。
        if (java.lang.Boolean.getBoolean(SIMULATE_FREE_PROPERTY)) return false
        val app = ApplicationManager.getApplication()
        if (app.isUnitTestMode) return true
        // 只在 internal mode（沙盒 IDE）有效，避免一般使用者加個 VM 參數就開啟 Pro
        if (app.isInternal && java.lang.Boolean.getBoolean(SIMULATE_PRO_PROPERTY)) return true
        // LicensingFacade 尚未初始化（IDE 剛啟動）時也視為沒有授權
        val stamp = LicensingFacade.getInstance()?.getConfirmationStamp(PRODUCT_CODE) ?: return false
        return GinLicenseVerifier.isValid(stamp)
    }

    /** 開啟 IDE 的授權對話框，並預先選好本外掛（照 JetBrains 官方範例）。 */
    fun requestLicense(message: String?) {
        ApplicationManager.getApplication().invokeLater({ showRegisterDialog(message) }, ModalityState.nonModal())
    }

    private fun showRegisterDialog(message: String?) {
        val actionManager = ActionManager.getInstance()
        // 開源版 IDE 是 RegisterPlugins，商業版是 Register
        val action = actionManager.getAction("RegisterPlugins") ?: actionManager.getAction("Register") ?: return
        val context = DataContext { dataId ->
            when (dataId) {
                "register.product-descriptor.code" -> PRODUCT_CODE
                "register.message" -> message
                else -> null
            }
        }
        ActionUtil.performAction(action, AnActionEvent.createEvent(context, Presentation(), "", ActionUiKind.NONE, null))
    }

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
            .addAction(NotificationAction.createSimpleExpiring(GinBundle.message("pro.required.activate")) {
                requestLicense(GinBundle.message("pro.required.content", feature))
            })
            .addAction(NotificationAction.createSimpleExpiring(GinBundle.message("pro.required.action")) {
                BrowserUtil.browse(MARKETPLACE_URL)
            })
            .notify(project)
        return false
    }
}
