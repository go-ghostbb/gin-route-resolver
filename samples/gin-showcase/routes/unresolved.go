package routes

import (
	"os"

	"github.com/gin-gonic/gin"
)

// Unresolved：9. 執行時才知道的前綴（例如讀設定或環境變數）。
// 路由仍會列出，推導不出來的部分以 {原始碼} 佔位，在 Gin Routes 中以灰色標示；
// 這類路由不參與重複路由檢查，避免誤報。
func Unresolved(r *gin.Engine) {
	prefix := os.Getenv("API_PREFIX")
	r.Group(prefix).GET("/unknown", ok) // → GET /{os.Getenv("API_PREFIX")}/unknown
}
