package sharedlib

// 外部 module 裡回傳固定前綴的函式：分析器要照常追進來（只有 Go SDK 的函式不追）。
func APIPrefix() string { return "/lib" }
