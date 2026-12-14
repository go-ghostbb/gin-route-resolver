package routes

import (
	"github.com/gin-gonic/gin"

	"example.com/gin-showcase/model"
)

// Swag：7. 依 swag 註解產生 .http（Pro）。
// 在行尾提示選單點「Open in HTTP Client」，或在 Gin Routes 工具列產生所有路由的請求。
func Swag(r *gin.Engine) {
	api := r.Group("/api/v1")
	api.POST("/orgs/:orgId/users", createUser) // path + query + body（巢狀 JSON）+ @Security header
	api.GET("/users/:id", getUser)             // 只有 path 參數
	api.DELETE("/users/:id", deleteUser)       // @Router 寫錯：.http 會加上提醒
	api.POST("/upload", upload)                // formData + file → multipart
	api.GET("/plain", plain)                   // 沒有 swag 註解 → 簡單格式
}

// createUser godoc
// @Summary     建立使用者
// @Description 在組織底下建立一個使用者
// @Accept      json
// @Produce     json
// @Param       orgId  path   int               true  "組織 ID"
// @Param       dryRun query  bool              false "只驗證不寫入" example(true)
// @Param       body   body   model.CreateUser  true  "使用者資料"
// @Security    ApiKeyAuth
// @Router      /orgs/{orgId}/users [post]
func createUser(c *gin.Context) { _ = model.CreateUser{} }

// getUser godoc
// @Summary 取得使用者
// @Param   id path int true "使用者 ID" example(42)
// @Router  /users/{id} [get]
func getUser(c *gin.Context) {}

// deleteUser 的 @Router 與實際路徑不一致（手寫的註解常會過時）
// @Summary 刪除使用者
// @Router  /accounts/{id} [delete]
func deleteUser(c *gin.Context) {}

// upload godoc
// @Summary 上傳頭像
// @Accept  mpfd
// @Param   avatar formData file   true  "頭像"
// @Param   note   formData string false "備註"
// @Router  /upload [post]
func upload(c *gin.Context) {}

// plain 沒有 swag 註解：產生 method + URL 的簡單格式。
func plain(c *gin.Context) {}
