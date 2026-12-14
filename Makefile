# Gin Route Resolver 常用指令。`make` 或 `make help` 列出所有目標。
#
# 可覆寫的變數（例如 make run GOLAND=/Applications/GoLand.app）：
#   GOLAND     本機 GoLand 路徑；存在時用它建置，免下載 IDE
#   JBR        建置用的 JDK（JetBrains Runtime）；有設定 JAVA_HOME 時以 JAVA_HOME 為準
#   PROJECT    run 系列開啟的 Go 專案（預設 samples/gin-showcase）

GOLAND  ?= $(HOME)/Applications/GoLand.app
JBR     ?= $(HOME)/Library/Java/JavaVirtualMachines/jbr-25.0.5.1/Contents/Home
PROJECT ?= $(CURDIR)/samples/gin-showcase

# JAVA_HOME：環境變數優先，否則用 JBR（存在時）
ifeq ($(strip $(JAVA_HOME)),)
  ifneq ($(wildcard $(JBR)),)
    export JAVA_HOME := $(JBR)
  endif
endif

# 本機有 GoLand 就用它，沒有時由 Gradle 下載
PLATFORM := $(if $(wildcard $(GOLAND)),-PplatformLocalPath=$(GOLAND),)
GRADLE   := ./gradlew $(PLATFORM)

.DEFAULT_GOAL := help
.PHONY: help build test perf verify verify-all check run run-free run-demo sandbox clean

help: ## 列出所有目標
	@grep -E '^[a-zA-Z_-]+:.*?## ' $(MAKEFILE_LIST) | awk 'BEGIN {FS = ":.*?## "} {printf "  \033[36m%-11s\033[0m %s\n", $$1, $$2}'

build: ## 打包外掛 → build/distributions/*.zip
	$(GRADLE) buildPlugin

test: ## 跑所有測試
	$(GRADLE) test

perf: ## 效能測試，含規模曲線（25～400 個 package）
	$(GRADLE) test --tests '*GinPerformanceTest*' -PginPerfScaling=true

verify: ## 相容性檢查（GoLand）
	$(GRADLE) verifyPlugin

verify-all: ## 相容性檢查（GoLand + IntelliJ IDEA Ultimate，與 CI 相同）
	$(GRADLE) verifyPlugin -PverifyIdea=true

check: ## 上傳前的完整檢查：測試 + 效能曲線 + 兩個 IDE 的相容性 + 打包
	$(GRADLE) test verifyPlugin buildPlugin -PverifyIdea=true -PginPerfScaling=true

run: ## 沙盒 IDE，開啟 PROJECT（預設完整範例 samples/gin-showcase），Pro 功能全開
	$(GRADLE) runIde -PrunIdeProject=$(PROJECT)

run-free: ## 同 run，但模擬沒有 Pro 授權（預覽免費版畫面）
	$(GRADLE) runIde -PrunIdeProject=$(PROJECT) -PginSimulateFree=true

run-demo: ## 沙盒 IDE，開啟路徑推導範例 samples/gin-demo
	$(GRADLE) runIde -PrunIdeProject=$(CURDIR)/samples/gin-demo

sandbox: ## 只更新沙盒裡的外掛，不啟動 IDE（IDE 開著時可搭配外掛重新載入）
	$(GRADLE) prepareSandbox_runIde

clean: ## 清除建置產物
	$(GRADLE) clean
