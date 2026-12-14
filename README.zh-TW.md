# Gin Route Resolver

[English](README.md) | 繁體中文

GoLand／IntelliJ IDEA Ultimate（需安裝 Go plugin）的 [gin](https://github.com/gin-gonic/gin) 路由外掛：
列出專案中每一條 gin 路由實際對外的路徑，包含所有 `Group()` 前綴。

## 為什麼需要

內建的 Endpoints 只會在**同一個函式內**用區域變數追 `Group()`，所以下面這種最常見的寫法，前綴就會遺失：

```go
// main.go
v1 := r.Group("/api/v1")
user.RegisterRoutes(v1.Group("/users"))

// user/routes.go：內建 Endpoints 只看得到 "/:id"
func RegisterRoutes(g *gin.RouterGroup) {
    g.GET("/:id", h.Get)   // 本外掛：GET /api/v1/users/:id
}
```

本外掛會跨函式、跨 package 追蹤 router group：函式參數、回傳值、struct 欄位、interface 方法、匿名函式都能推導。

## 功能

- **Gin Routes 工具視窗**（下方，圖示在左下角）：列出 Method、Path、位置；右側詳細面板顯示選取路由的 handler 與 middleware。
  - 可以過濾、排序。
  - 雙擊跳到註冊處。
  - 右鍵可「Go to Handler」或「Copy Path」。
  - 程式碼變動後自動更新。
- **行尾路由提示**：在註冊那一行的行尾以小字顯示 `🍸 GET /api/v1/users/:id`。
  - 滑過出現底線，點擊跳出選單：Copy Path、Copy URL、Copy as cURL、Show in Gin Routes、Go to Handler。
  - Copy URL／cURL 使用的 Base URL 也在同一個選單設定（預設 `http://localhost:8080`，每個專案各自保存）。
  - 可從 Gin Routes 工具列的切換按鈕開關。
- **內建 Endpoints 整合**：在 Endpoints 工具視窗的 framework 篩選中新增「Gin」。
  也可以在 Search Everywhere（連按兩下 <kbd>Shift</kbd>）的「URLs」分頁搜尋 gin 路由，HTTP Client 也能解析到。
  需要內建的 Microservices 外掛，GoLand 與 IntelliJ IDEA Ultimate 都有附。

### Pro 功能（訂閱制）

- **產生 .http 請求**：行尾提示選單的「Open in HTTP Client」，或 Gin Routes 工具列的「Generate .http」，會為選取（或目前顯示）的路由產生 scratch 檔。
  - handler 有 [swag](https://github.com/swaggo/swag) 註解時，帶入 query／header 參數、`Content-Type`／`Accept`、`@Security` 對應的 header，並依 `@Param ... body` 的 struct（`json`／`example` tag）產生 JSON 範例。
  - 沒有 swag 註解時維持原本的簡單格式（method + URL，POST／PUT／PATCH 附 `{}`）。
  - URL 一律使用分析出的完整路徑；`@Router` 與實際不符時會加註提醒。
  - 內建 Endpoints 工具視窗的「HTTP Client」分頁也會使用同一份 swag 資料（參數、header、JSON body）。
- **重複路由檢查**：標出會讓 gin 啟動時 panic 的註冊——同 method 同路徑註冊兩次，或同位置參數名稱不同（`/users/:id` 與 `/users/:name`）。
- **完整 middleware 列表**：Gin Routes 右側的詳細面板依執行順序列出 handler 前的所有 middleware；雙擊跳到定義，右鍵可跳到註冊處。包含
  `gin.Default()` 的 Logger／Recovery、註冊前的 `Use()`、`Group()` 參數、路由本身的 middleware。

## 安裝

在 *Settings → Plugins → Marketplace* 搜尋 **Gin Route Resolver**。

要手動安裝的話，從 [GitHub Releases](https://github.com/go-ghostbb/gin-endpoints/releases) 下載 ZIP
或自行建置（見[開發](#開發)），再到 *Settings → Plugins → ⚙ → Install Plugin from Disk...* 選擇 ZIP。

需求：GoLand 2026.3 以上，或 IntelliJ IDEA Ultimate 2026.3 以上並安裝 Go plugin。

## 支援的寫法

| 情境 | 範例 |
|---|---|
| 區域變數、巢狀 group、`{}` 區塊 | `v1 := r.Group("/v1"); v1.GET(...)` |
| 透過函式參數跨檔案、跨 package 傳遞 | `user.Register(v1.Group("/users"))` |
| 同一個函式掛在多個 group 下（每個 group 各列一條） | `registerCommon(v1); registerCommon(v2)` |
| 函式回傳 group | `func newOps(e *gin.Engine) *gin.RouterGroup { return e.Group("/ops") }` |
| struct 欄位、constructor | `&AdminRouter{group: g}` → `a.group.GET(...)` |
| 經由 interface 方法呼叫（以型別比對實作） | `for _, c := range ctrls { c.Register(api) }` |
| 匿名函式（立即呼叫、指派給變數） | `func(g *gin.RouterGroup){...}(r.Group("/x"))` |
| 串接、`Use()` | `r.Group("/x").Use(mw).GET(...)` |
| 路徑運算 | 常數、`+` 串接、`fmt.Sprintf`、`path.Join` |
| 註冊方法 | `GET POST PUT PATCH DELETE HEAD OPTIONS Any Handle Match Static StaticFS StaticFile StaticFileFS` |

無法靜態推導的部分（例如從設定檔讀出的前綴）會顯示為 `{cfg.Prefix}` 或 `{?}` 並以灰色標示，路由仍會列出。
`*gin.Engine` 一律視為根路徑 `/`。`_test.go` 與 `vendor/` 不納入。

## 效能

分析結果會快取，直到 Go 程式碼變動才重算。分析在背景執行，不會卡住編輯器：
100 個 package、1,200 條路由的專案約 2 秒，400 個 package、4,800 條路由約 5 秒。
每次分析完會把耗時寫一行到 idea.log（*Help → Show Log in Finder*），
滑鼠移到 Gin Routes 工具視窗的「N routes」上也會顯示同樣的內容。

## 開發

需求：JDK 21 以上（可用 GoLand 內附的 JBR）。

常用指令都包在 `Makefile` 裡，執行 `make` 可以列出全部。有 `~/Applications/GoLand.app` 時會直接用它（可用 `GOLAND=...` 覆寫）。

| 指令 | 用途 |
|---|---|
| `make test` / `make build` | 跑測試／打包外掛 zip |
| `make check` | 與 CI 相同的完整檢查：測試、效能曲線、GoLand 與 IntelliJ IDEA Ultimate 相容性、打包 |
| `make run` | 沙盒 IDE 開啟 `samples/gin-showcase`（涵蓋所有支援的寫法與 Pro 功能） |
| `make run-free` | 同上，但模擬沒有 Pro 授權（`-PginSimulateFree=true`），預覽免費版畫面 |
| `make run-demo` | 沙盒 IDE 開啟 `samples/gin-demo`（路徑推導） |

對應的 Gradle 指令：

```bash
# 用本機 GoLand 建置，免下載（也可以寫在 ~/.gradle/gradle.properties）
./gradlew buildPlugin -PplatformLocalPath="$HOME/Applications/GoLand.app"

# 啟動沙盒 IDE 試用，開啟 samples/gin-demo 驗證
./gradlew runIde -PplatformLocalPath="$HOME/Applications/GoLand.app"
```

產出的外掛 ZIP 在 `build/distributions/`。

改完程式後要重開 `runIde` 才會生效；這個外掛目前無法動態重新載入。
`./gradlew prepareSandbox_runIde` 可以只更新沙盒，不啟動 IDE。

### 測試

```bash
./gradlew test -PplatformLocalPath="$HOME/Applications/GoLand.app"

# 額外跑效能規模曲線（25～400 個 package）
./gradlew test --tests '*GinPerformanceTest*' -PginPerfScaling=true -PplatformLocalPath="$HOME/Applications/GoLand.app"
```

| 測試 | 內容 |
|---|---|
| `GinRouteCollectorTest` | 整合測試：在真的 Go 專案上跑分析。`samples/gin-demo` 本身就是測試資料，註解裡寫的預期路徑都會被驗證 |
| `GinPerformanceTest` | 產生 N 個 package 的合成專案，量測耗時，驗證每條路由都推導完整；推導步數或搜尋次數超過每個 package 的固定上限就失敗 |
| `GinPathsTest` | 路徑接法的單元測試 |

整合測試用 GOPATH 模式解析 import。
`src/test/testData/goroot` 是假的 Go SDK，只有 `fmt`、`net/http`、`path`。
`src/test/testData/gopath` 是 gin 的假套件，只有型別與方法簽章。
範例用到新的 gin API 時，記得補到假套件裡。

### 相容性檢查

```bash
# GoLand（有設定 platformLocalPath 就用本機的）
./gradlew verifyPlugin -PplatformLocalPath="$HOME/Applications/GoLand.app"

# 再加上 IntelliJ IDEA Ultimate（第一次會下載）
./gradlew verifyPlugin -PverifyIdea=true -PplatformLocalPath="$HOME/Applications/GoLand.app"
```

要調低 `gradle.properties` 的 `pluginSinceBuild` 前，先用那個版本跑過 verifier。

### CI 與發版

GitHub Actions（`.github/workflows/`）：

| Workflow | 觸發時機 | 內容 |
|---|---|---|
| `build.yml` | push 到 `main`、開 PR | 建置 ZIP、跑所有測試（含效能曲線）、驗證 GoLand 與 IntelliJ IDEA Ultimate |
| `release.yml` | 推 `v*` tag | 由 tag 決定版本、更新 `CHANGELOG.md`、測試與驗證、發佈到 JetBrains Marketplace、建立 GitHub Release、把 CHANGELOG commit 回 `main` |

發新版：平常把修改記在 `CHANGELOG.md` 的 `## [Unreleased]` 底下，發版時只要推 tag：

```bash
git tag v1.0.1 && git push origin v1.0.1
```

其他資訊都由 tag 決定：

- `version` 與外掛的 `release-version`（`1.0.1` → `10`）；`gradle.properties` 的 `version` 只用於本機建置。
- `release-date`：同一個主要版本最早的 tag 日期（`v1.0.1` 沿用 `v1.0.0` 的日期），符合 JetBrains 授權的規則。
- `CHANGELOG.md`：`[Unreleased]` 改成 `1.0.1`，外掛的 What's New 與 GitHub Release 說明也取自這一段。

付費外掛不能是 `0.x`，tag 從 `v1.0.0` 開始。

發佈需要 Repository secret `PUBLISH_TOKEN`（JetBrains Marketplace 的 Token）。

### 架構

介面相關的 package 只從 `GinRouteService` 讀資料；`analysis` package 沒有任何介面程式碼。

| 檔案 | 說明 |
|---|---|
| `analysis/GinResolver.kt` | 核心：跨函式的資料流追蹤（參數 ↔ 呼叫點綁定、回傳值、變數、欄位、interface） |
| `analysis/GinRouteCollector.kt` | 用 word index 找出候選檔案並收集路由，同時記錄效能統計 |
| `analysis/GinRouteService.kt` | 專案層級快取，Go 程式碼變動才失效 |
| `analysis/GinRoute.kt`、`GinPaths.kt`、`GinPsi.kt` | 路由資料與索引、與 gin 相同的路徑接法、Go PSI 工具 |
| `ui/GinRoutesPanel.kt`、`GinRoutesToolWindowFactory.kt` | Gin Routes 工具視窗 |
| `hints/GinRouteInlayManager.kt`、`GinRouteInlayRenderer.kt`、`GinRouteInlayPopup.kt` | 行尾路由提示：自繪 inlay、滑鼠處理、點擊選單 |
| `endpoints/` | 內建 Endpoints 與 URL 解析整合（選用相依 `com.intellij.microservices.ui`） |
| `GinIcons.kt`、`ui/GinUi.kt`、`GinBundle.kt` | 圖示、共用介面工具、介面文字 |

## 授權

[Apache License 2.0](LICENSE)。Copyright 2026 ghostbb。
