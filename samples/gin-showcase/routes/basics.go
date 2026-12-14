package routes

import (
	"net/http"

	"github.com/gin-gonic/gin"
)

// Basics：1. 基本寫法。
func Basics(r *gin.Engine) {
	// 直接在 engine 上註冊（*gin.Engine 一律視為根路徑 /）
	r.GET("/basic/health", ok) // → GET /basic/health

	// 區域變數 group + 區塊寫法
	b := r.Group("/basic")
	{
		// 所有 HTTP method
		b.POST("/items", ok)       // → POST /basic/items
		b.PUT("/items/:id", ok)    // → PUT /basic/items/:id
		b.PATCH("/items/:id", ok)  // → PATCH /basic/items/:id
		b.DELETE("/items/:id", ok) // → DELETE /basic/items/:id
		b.HEAD("/items", ok)       // → HEAD /basic/items
		b.OPTIONS("/items", ok)    // → OPTIONS /basic/items

		// Any：註冊所有 method，列表中顯示成 ANY
		b.Any("/any", ok) // → ANY /basic/any

		// Handle / Match：method 由參數指定
		b.Handle(http.MethodGet, "/handle", ok)                          // → GET /basic/handle
		b.Match([]string{http.MethodGet, http.MethodPost}, "/match", ok) // → GET、POST /basic/match

		// 巢狀 group（串接呼叫）
		b.Group("/v1").Group("/nested").GET("/deep", ok) // → GET /basic/v1/nested/deep
	}

	// 靜態檔案：gin 同時註冊 GET 與 HEAD；目錄型會加上 /*filepath
	r.Static("/static", "./public")                               // → GET、HEAD /static/*filepath
	r.StaticFS("/fs", http.Dir("./public"))                       // → GET、HEAD /fs/*filepath
	r.StaticFile("/robots.txt", "./robots.txt")                   // → GET、HEAD /robots.txt
	r.StaticFileFS("/logo.png", "logo.png", http.Dir("./public")) // → GET、HEAD /logo.png
}
