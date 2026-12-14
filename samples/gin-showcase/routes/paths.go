package routes

import (
	"fmt"
	"path"

	"github.com/gin-gonic/gin"

	"example.com/gin-showcase/config"
)

const pathsPrefix = "/paths"

// Paths：2. 路徑運算式（都能靜態算出結果）。
func Paths(r *gin.Engine) {
	p := r.Group(pathsPrefix) // 常數

	p.GET("/concat"+"/plus", ok)                       // 字串相加      → GET /paths/concat/plus
	p.GET(path.Join("/join", "a"), ok)                 // path.Join     → GET /paths/join/a
	p.GET(fmt.Sprintf("/sprintf/%s", config.Version), ok) // fmt.Sprintf → GET /paths/sprintf/v2
	p.GET(config.SharedPrefix+"/cross", ok)            // 跨 package 常數 → GET /paths/shared/cross

	id := "/:id"
	p.GET("/local"+id, ok) // 區域變數 → GET /paths/local/:id

	p.GET("/files/*filepath", ok) // 路徑參數與萬用參數 → GET /paths/files/*filepath
}
