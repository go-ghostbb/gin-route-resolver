import org.jetbrains.changelog.Changelog
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import org.jetbrains.kotlin.gradle.dsl.JvmDefaultMode
import org.jetbrains.intellij.platform.gradle.IntelliJPlatformType
import org.jetbrains.intellij.platform.gradle.TestFrameworkType

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.changelog")
    id("org.jetbrains.intellij.platform")
}

// Read more: https://plugins.jetbrains.com/docs/intellij/tools-intellij-platform-gradle-plugin.html
dependencies {
    testImplementation(libs.junit)

    intellijPlatform {
        // 開發時可在 gradle.properties 設定 platformLocalPath 指向本機 GoLand，省去下載
        val localPath = providers.gradleProperty("platformLocalPath").orNull
        if (!localPath.isNullOrBlank()) {
            local(localPath)
        } else {
            goland(providers.gradleProperty("platformVersion"))
        }

        bundledPlugin("org.jetbrains.plugins.go")
        testFramework(TestFrameworkType.Platform)
    }
}

kotlin {
    compilerOptions {
        // 實作平台的 interface 時，不要在我們的類別裡產生「轉呼叫介面預設方法」的轉接方法。
        // 否則 Plugin Verifier 會把這些自動產生的方法當成「覆寫了平台 internal / experimental API」
        // （例如 ToolWindowFactory 的 getAnchor / getIcon / manage），internal API 會被 Marketplace 審核退件。
        jvmDefault = JvmDefaultMode.NO_COMPATIBILITY
    }
}

tasks.test {
    // 整合測試讀取的測試資料不在 classpath 上，要告訴 Gradle：這些檔案變了也要重跑測試
    inputs.dir("src/test/testData")
    inputs.dir("samples")
    // -PginPerfScaling=true：額外跑效能規模曲線（GinPerformanceTest.testScaling）
    systemProperty("gin.perf.scaling", providers.gradleProperty("ginPerfScaling").getOrElse("false"))
}

tasks.runIde {
    // internal mode：沙盒 IDE 有 Tools → View PSI Structure，可以看 Go PSI 樹
    jvmArgs("-Didea.is.internal=true", "-Xmx3g")
    // -PrunIdeProject=/path/to/go/project：沙盒 IDE 啟動時直接開該專案
    providers.gradleProperty("runIdeProject").orNull?.takeIf { it.isNotBlank() }?.let { args(it) }
    // Marketplace 核准前拿不到授權，沙盒 IDE 預設模擬「有 Pro 授權」（只在 internal mode 有效，見 GinLicense）
    systemProperty("gin.simulate.pro", "true")
    // -PginSimulateFree=true：模擬沒有 Pro 授權，預覽免費版的畫面（優先於 gin.simulate.pro）
    systemProperty("gin.simulate.free", providers.gradleProperty("ginSimulateFree").getOrElse("false"))
}

intellijPlatform {
    pluginConfiguration {
        // 外掛的「What's New」：取 CHANGELOG.md 中目前版本的段落（找不到就用 Unreleased）
        changeNotes = provider {
            with(changelog) {
                renderItem(
                    (getOrNull(project.version.toString()) ?: getUnreleased())
                        .withHeader(false)
                        .withEmptySections(false),
                    Changelog.OutputType.HTML,
                )
            }
        }
        // 付費外掛（freemium）：Marketplace 依 product code 管理授權；optional = 沒有授權也能用免費功能。
        // 程式碼中的 product code 見 GinLicense.PRODUCT_CODE，兩者必須一致。
        // 注意：Marketplace 核准付費申請之前，帶有 product-descriptor 的版本無法上傳。
        productDescriptor {
            code = providers.gradleProperty("pluginProductCode")
            optional = true
            // 這個主要版本第一次發佈的日期（yyyyMMdd）。發版時由 release.yml 依 tag 傳入 -PpluginReleaseDate；
            // 本機建置沒有傳時用今天
            releaseDate = providers.gradleProperty("pluginReleaseDate")
                .orElse(provider { LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) })
            // 主要版本號（major + minor），例如 1.0.0 → 10、1.2.3 → 12；必須至少兩位數且不以 0 開頭（0.x 版不能當付費外掛）；Marketplace 用它判斷授權涵蓋哪些版本
            releaseVersion = provider { project.version.toString().split('.').take(2).joinToString("") }
        }
        ideaVersion {
            sinceBuild = providers.gradleProperty("pluginSinceBuild")
            untilBuild = provider { null }
        }
    }

    // ./gradlew verifyPlugin：用 JetBrains 官方 Plugin Verifier 檢查相容性（Marketplace 審核也會跑）
    pluginVerification {
        ides {
            // 有設定本機 GoLand 就用本機的（快）；否則讓工具挑選相容範圍內的建議版本（會下載）
            val localPath = providers.gradleProperty("platformLocalPath").orNull
            if (!localPath.isNullOrBlank()) local(file(localPath)) else recommended()
            // -PverifyIdea=true：再驗證 IntelliJ IDEA Ultimate（Go plugin 從 Marketplace 取得；第一次會下載 IDE）
            // CI 一律開啟；本機預設關閉，避免每次都多花幾分鐘
            if (providers.gradleProperty("verifyIdea").orNull == "true") {
                create(IntelliJPlatformType.IntellijIdeaUltimate, providers.gradleProperty("platformVersion"))
            }
        }
    }

    // ./gradlew publishPlugin：第二版之後用這個上傳；Token 在 Marketplace 個人頁面產生，放環境變數，不要寫進檔案
    publishing {
        token = providers.environmentVariable("PUBLISH_TOKEN")
    }
}
