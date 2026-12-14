package os

import "syscall"

// 與真實 SDK 一樣有函式本體：分析器不可追進 SDK 函式，否則會把 syscall 的內部實作當成路徑。
func Getenv(key string) string {
	v, _ := syscall.Getenv(key)
	return v
}
