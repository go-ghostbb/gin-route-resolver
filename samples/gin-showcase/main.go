// gin-showcase：Gin Route Resolver 支援的所有寫法，每一行註冊旁的註解就是預期結果。
//
// 開啟方式：make run（Pro 全開）或 make run-free（模擬沒有授權）。
// 每一類寫法一個檔案（routes/ 底下），依序是：
//
//	1. basics.go      直接註冊、group、巢狀、所有 HTTP method、Any / Handle / Match、靜態檔案
//	2. paths.go       路徑運算式：常數、字串相加、path.Join、fmt.Sprintf、跨 package 常數、區域變數
//	3. funcs.go       group 當參數傳遞、同一函式掛多處、函式回傳 group、多回傳值、匿名函式
//	4. structs.go     struct 欄位保存 group、constructor、method value 當 handler
//	5. interfaces.go  透過 interface 呼叫（依型別比對實作，不會誤判同名方法）
//	6. middleware.go  middleware 清單（Pro）：右側面板依序列出，雙擊跳到定義
//	7. swag.go        依 swag 註解產生 .http（Pro）：行尾提示 → Open in HTTP Client
//	8. conflicts.go   重複／衝突路由（Pro）：路徑字串上出現黃色警告
//	9. unresolved.go  推導不出來的前綴：以 {原始碼} 佔位、灰色標示
//
// 註解中的「mw:」是這條路由的完整 middleware（執行順序），所有路由都以
// gin.Logger()、gin.Recovery()、routes.Cors() 開頭（gin.Default() 自帶兩個 + 下方的 r.Use），註解裡省略不寫。
package main

import (
	"github.com/gin-gonic/gin"

	"example.com/gin-showcase/routes"
)

// @title Gin Showcase
// @securityDefinitions.apikey ApiKeyAuth
// @in header
// @name X-API-Key
func main() {
	r := gin.Default() // 自帶 gin.Logger()、gin.Recovery()
	r.Use(routes.Cors())

	routes.Basics(r)      // 1. /basic/...
	routes.Paths(r)       // 2. /paths/...
	routes.Funcs(r)       // 3. /funcs/...
	routes.Structs(r)     // 4. /structs/...
	routes.Interfaces(r)  // 5. /iface/...
	routes.Middlewares(r) // 6. /mw/...
	routes.Swag(r)        // 7. /api/v1/...
	routes.Conflicts(r)   // 8. /conflicts/...
	routes.Unresolved(r)  // 9. 推導不出來的前綴

	_ = r.Run(":8080")
}
