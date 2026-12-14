package routes

import "github.com/gin-gonic/gin"

// Structs：4. 把 group 存在 struct 欄位裡。
func Structs(r *gin.Engine) {
	// constructor 存進欄位，method 內再取出
	NewAdminRouter(r.Group("/structs/admin")).Register()

	// 欄位在建立 struct 時直接指定
	s := &Server{api: r.Group("/structs/api")}
	s.routes()
}

type AdminRouter struct {
	group *gin.RouterGroup
}

func NewAdminRouter(g *gin.RouterGroup) *AdminRouter {
	return &AdminRouter{group: g}
}

func (a *AdminRouter) Register() {
	a.group.GET("/dashboard", a.dashboard) // method value 當 handler → GET /structs/admin/dashboard
	users := a.group.Group("/users")
	users.DELETE("/:id", a.dashboard) // → DELETE /structs/admin/users/:id
}

func (a *AdminRouter) dashboard(c *gin.Context) {}

type Server struct {
	api *gin.RouterGroup
}

func (s *Server) routes() {
	s.api.GET("/me", ok) // → GET /structs/api/me
}
