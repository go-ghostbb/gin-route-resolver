package routes

import "github.com/gin-gonic/gin"

// Funcs：3. 經過函式傳遞的 group。
func Funcs(r *gin.Engine) {
	f := r.Group("/funcs")

	// group 當參數傳入，函式內再往下傳（參數型別也可以是 gin.IRouter）
	registerUsers(f.Group("/users"))

	// 同一個註冊函式掛在多個 group 下：每個 group 各列一次
	registerVersion(f.Group("/v1"))
	registerVersion(f.Group("/v2"))

	// 函式回傳 group，直接串接
	newOps(r).GET("/status", ok) // → GET /funcs/ops/status

	// 多回傳值：取第一個回傳值
	g, err := newGroupWithErr(f)
	if err == nil {
		g.GET("/multi", ok) // → GET /funcs/multi-ret/multi
	}

	// 匿名函式：立即呼叫
	func(grp *gin.RouterGroup) {
		grp.DELETE("/cache", ok) // → DELETE /funcs/closure/cache
	}(f.Group("/closure"))

	// 匿名函式：指派給變數再呼叫
	register := func(grp *gin.RouterGroup) {
		grp.POST("/hook", ok) // → POST /funcs/var-closure/hook
	}
	register(f.Group("/var-closure"))
}

func registerUsers(g *gin.RouterGroup) {
	g.GET("", ok)     // → GET /funcs/users
	g.GET("/:id", ok) // → GET /funcs/users/:id
	registerProfile(g.Group("/:id/profile"))
}

func registerProfile(g gin.IRouter) {
	g.PUT("", ok) // → PUT /funcs/users/:id/profile
}

func registerVersion(g *gin.RouterGroup) {
	g.GET("/version", ok) // → GET /funcs/v1/version、GET /funcs/v2/version
}

func newOps(e *gin.Engine) *gin.RouterGroup {
	return e.Group("/funcs/ops")
}

func newGroupWithErr(parent *gin.RouterGroup) (*gin.RouterGroup, error) {
	return parent.Group("/multi-ret"), nil
}
