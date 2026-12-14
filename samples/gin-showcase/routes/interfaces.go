package routes

import "github.com/gin-gonic/gin"

// Interfaces：5. 透過 interface 呼叫，依型別找出所有實作。
func Interfaces(r *gin.Engine) {
	i := r.Group("/iface")

	// for range 一組 controller
	for _, c := range controllers() {
		c.Register(i)
	}

	// interface 變數
	var c Controller = reportController{}
	c.Register(i.Group("/single"))
}

type Controller interface {
	Register(g *gin.RouterGroup)
}

type orderController struct{}

func (orderController) Register(g *gin.RouterGroup) {
	g.GET("/orders", ok) // → GET /iface/orders、GET /iface/single/orders
}

type payController struct{}

func (payController) Register(g *gin.RouterGroup) {
	g.POST("/pay/notify", ok) // → POST /iface/pay/notify、POST /iface/single/pay/notify
}

type reportController struct{}

func (reportController) Register(g *gin.RouterGroup) {
	g.GET("/reports", ok) // → GET /iface/reports、GET /iface/single/reports
}

func controllers() []Controller {
	return []Controller{orderController{}, payController{}}
}

// 干擾項：同名、同參數數量，但參數型別不同的 interface。
// 上面的 controller 都沒有實作 Seeder，所以 s.Register("/decoy") 不會被當成 Controller.Register 的呼叫，
// 不會出現 /decoy/... 路由。
type Seeder interface {
	Register(name string)
}

func seed(s Seeder) {
	s.Register("/decoy")
}
