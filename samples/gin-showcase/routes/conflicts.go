package routes

import "github.com/gin-gonic/gin"

// Conflicts：8. 會讓 gin 啟動時 panic 的路由（Pro）。
// 標示 ← 的路徑字串會出現黃色警告，滑鼠移上去可看原因與另一條路由的位置。
func Conflicts(r *gin.Engine) {
	c := r.Group("/conflicts")

	// DUPLICATE：同 method 同路徑註冊兩次（經由不同 group 到同一路徑也算）
	c.GET("/dup", ok)           // ←
	r.GET("/conflicts/dup", ok) // ←

	// WILDCARD：同一位置的路徑參數名稱不同
	c.GET("/users/:id", ok)    // ←
	c.GET("/users/:name", ok)  // ←
	c.DELETE("/users/:id", ok) // 不同 method 各自一棵路由樹，不會衝突

	// Any 會註冊所有 method，所以與 POST 重複
	c.Any("/any", ok)  // ←
	c.POST("/any", ok) // ←
}
