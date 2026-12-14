package routes

import "github.com/gin-gonic/gin"

// ok 是大部分範例共用的 handler。
func ok(c *gin.Context) {}

// Cors 在 main.go 以 r.Use(routes.Cors()) 套用到所有路由。
func Cors() gin.HandlerFunc { return func(c *gin.Context) { c.Next() } }

func rateLimit() gin.HandlerFunc { return func(c *gin.Context) { c.Next() } }
func auth() gin.HandlerFunc      { return func(c *gin.Context) { c.Next() } }
func audit() gin.HandlerFunc     { return func(c *gin.Context) { c.Next() } }
func adminOnly() gin.HandlerFunc { return func(c *gin.Context) { c.Next() } }
