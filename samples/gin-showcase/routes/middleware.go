package routes

import "github.com/gin-gonic/gin"

// Middlewares：6. middleware 清單（Pro）。
// 在 Gin Routes 選取路由，右側面板依序列出；雙擊跳到定義，右鍵 Go to Registration 跳到加入的地方。
func Middlewares(r *gin.Engine) {
	m := r.Group("/mw", rateLimit()) // Group 的參數
	m.Use(auth())                    // Use 只影響之後註冊的路由

	m.GET("/route-level", audit(), ok) // 路由本身的 middleware 接在最後  mw: rateLimit auth audit
	m.GET("/before", ok)               //                                 mw: rateLimit auth
	m.Use(audit())
	m.GET("/after", ok) // 在 m.Use(audit()) 之後                          mw: rateLimit auth audit

	registerAdmin(m.Group("/admin")) // 傳進函式，函式內再 Use

	r.Group("/mw/chain").Use(rateLimit()).GET("/x", ok) // 串接 Use       mw: rateLimit

	authMW := auth()
	r.Group("/mw/var", authMW).GET("/x", ok) // middleware 存在變數裡      mw: authMW

	bare := gin.New()
	bare.GET("/mw/bare", ok) // gin.New() 沒有任何 middleware（也沒有 routes.Cors()）  mw: （無）
}

func registerAdmin(g *gin.RouterGroup) {
	g.GET("/stats", ok) // mw: rateLimit auth audit
	g.Use(adminOnly())
	g.GET("/users", ok) // mw: rateLimit auth audit adminOnly
}
