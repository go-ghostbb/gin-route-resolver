# Gin Route Resolver

English | [繁體中文](README.zh-TW.md)

A [gin](https://github.com/gin-gonic/gin) route plugin for GoLand and IntelliJ IDEA Ultimate (with the Go plugin).
It lists every gin route in your project with the path it is actually served at, including all `Group()` prefixes.

## Why

The built-in Endpoints tool window only follows `Group()` through local variables **inside one function**,
so the prefix is lost in one of the most common layouts:

```go
// main.go
v1 := r.Group("/api/v1")
user.RegisterRoutes(v1.Group("/users"))

// user/routes.go: built-in Endpoints only sees "/:id"
func RegisterRoutes(g *gin.RouterGroup) {
    g.GET("/:id", h.Get)   // this plugin: GET /api/v1/users/:id
}
```

This plugin traces router groups across functions and packages: through parameters, return values,
struct fields, interface methods and closures.

## Features

- **Gin Routes tool window** (bottom; its icon is in the lower-left toolbar): method, path and location, with a details panel on the right for the selected route (handler and middleware chain).
  - Filter and sort the list.
  - Double-click a route to jump to its registration.
  - Right-click for *Go to Handler* and *Copy Path*.
  - The list updates automatically when the code changes.
- **Inline route hints**: shows `🍸 GET /api/v1/users/:id` in small text at the end of each registration line.
  - Hover to underline it, then click to open a menu: *Copy Path*, *Copy URL*, *Copy as cURL*, *Show in Gin Routes*, *Go to Handler*.
  - Set the base URL used by *Copy URL* / *Copy as cURL* in the same menu (default `http://localhost:8080`, saved per project).
  - Turn the hints on or off with the toggle button in the Gin Routes toolbar.
- **Built-in Endpoints integration**: adds a *Gin* framework to the Endpoints tool window.
  Gin routes can also be found in the *URLs* tab of Search Everywhere (press <kbd>Shift</kbd> twice), and resolved in the HTTP Client.
  This requires the bundled Microservices plugin, which GoLand and IntelliJ IDEA Ultimate include.

### Pro features (subscription)

- **Generate .http requests**: *Open in HTTP Client* in the hint menu, or *Generate .http* in the Gin Routes toolbar, writes a scratch file for the selected (or all shown) routes.
  - If the handler has [swag](https://github.com/swaggo/swag) annotations, the request includes query/header parameters, `Content-Type`/`Accept`, `@Security` headers and a JSON body sample built from the `@Param ... body` struct (`json`/`example` tags).
  - Without swag annotations, the request uses the plain format (method + URL, `{}` body for POST/PUT/PATCH).
  - The URL always uses the resolved path. If `@Router` disagrees, a note is added.
  - The *HTTP Client* tab of the built-in Endpoints tool window uses the same swag data (parameters, headers and JSON body).
- **Duplicate route inspection**: warns about registrations that would make gin panic at startup:
  the same method and path registered twice, or different parameter names at the same position (`/users/:id` vs `/users/:name`).
- **Middleware chain**: the details panel on the right of Gin Routes lists every middleware that runs before the handler, in order. Double-click one to jump to its definition; right-click for *Go to Registration*. The chain includes
  `gin.Default()`'s Logger/Recovery, `Use()` calls before the registration, `Group()` arguments and route-level handlers.

## Installation

Search for **Gin Route Resolver** in *Settings → Plugins → Marketplace*.

To install a build manually, download the ZIP from
[GitHub Releases](https://github.com/go-ghostbb/gin-endpoints/releases) or build it yourself
(see [Development](#development)), then use *Settings → Plugins → ⚙ → Install Plugin from Disk...*.

Requirements: GoLand 2026.3 or later, or IntelliJ IDEA Ultimate 2026.3 or later with the Go plugin.

## Supported patterns

| Pattern | Example |
|---|---|
| Local variables, nested groups, `{}` blocks | `v1 := r.Group("/v1"); v1.GET(...)` |
| Groups passed as parameters across files and packages | `user.Register(v1.Group("/users"))` |
| One function mounted under several groups (listed once per group) | `registerCommon(v1); registerCommon(v2)` |
| Functions returning a group | `func newOps(e *gin.Engine) *gin.RouterGroup { return e.Group("/ops") }` |
| Struct fields and constructors | `&AdminRouter{group: g}` → `a.group.GET(...)` |
| Calls through interface methods (matched by type) | `for _, c := range ctrls { c.Register(api) }` |
| Closures (called immediately or assigned to a variable) | `func(g *gin.RouterGroup){...}(r.Group("/x"))` |
| Chaining and `Use()` | `r.Group("/x").Use(mw).GET(...)` |
| Path expressions | constants, `+`, `fmt.Sprintf`, `path.Join` |
| Registration methods | `GET POST PUT PATCH DELETE HEAD OPTIONS Any Handle Match Static StaticFS StaticFile StaticFileFS` |

Parts that cannot be resolved statically (for example a prefix read from a config file) are shown as
`{cfg.Prefix}` or `{?}` in gray; the route is still listed.
`*gin.Engine` is always treated as the root `/`. `_test.go` files and `vendor/` are ignored.

## Performance

Results are cached until Go code changes. A full analysis runs in the background and never blocks the editor:
it takes about 2 seconds for a 100-package / 1,200-route project and about 5 seconds for 400 packages / 4,800 routes.
After each analysis the plugin writes one line with timings to idea.log (*Help → Show Log in Finder/Explorer*);
the same text appears when you hover over "N routes" in the Gin Routes tool window.

## Development

Requirements: JDK 21+ (the JBR bundled with GoLand works).

The `Makefile` wraps the common commands; run `make` to list them. It uses `~/Applications/GoLand.app` when present
(override with `GOLAND=...`).

| Command | What it does |
|---|---|
| `make test` / `make build` | Run tests / build the plugin zip |
| `make check` | Everything CI runs: tests, performance scaling, compatibility with GoLand and IntelliJ IDEA Ultimate, zip |
| `make run` | Sandbox IDE with `samples/gin-showcase`, which covers every supported pattern and Pro feature |
| `make run-free` | Same, simulating no Pro license (`-PginSimulateFree=true`) to preview the free version |
| `make run-demo` | Sandbox IDE with `samples/gin-demo` (path resolution) |

The equivalent Gradle commands:

```bash
# Build against a local GoLand installation (no download; can also go in ~/.gradle/gradle.properties)
./gradlew buildPlugin -PplatformLocalPath="$HOME/Applications/GoLand.app"

# Start a sandbox IDE; open samples/gin-demo to try it out
./gradlew runIde -PplatformLocalPath="$HOME/Applications/GoLand.app"
```

The plugin ZIP is written to `build/distributions/`.

After a code change, restart `runIde` to pick it up; dynamic plugin reload does not currently work for this plugin.
`./gradlew prepareSandbox_runIde` updates the sandbox without starting the IDE.

### Tests

```bash
./gradlew test -PplatformLocalPath="$HOME/Applications/GoLand.app"

# Also run the performance scaling series (25 to 400 packages)
./gradlew test --tests '*GinPerformanceTest*' -PginPerfScaling=true -PplatformLocalPath="$HOME/Applications/GoLand.app"
```

| Test | What it covers |
|---|---|
| `GinRouteCollectorTest` | Integration tests on a real Go project. `samples/gin-demo` is the test data: every expected path written in its comments is verified |
| `GinPerformanceTest` | Generates a synthetic N-package project, measures the analysis time, checks that every route resolves completely, and fails if resolver steps or searches exceed a fixed per-package budget |
| `GinPathsTest` | Unit tests for path joining |

The integration tests resolve imports in GOPATH mode.
`src/test/testData/goroot` is a stub Go SDK containing only `fmt`, `net/http` and `path`.
`src/test/testData/gopath` is a stub gin package with type and method signatures only.
If the sample starts using a new gin API, add it to the stub.

### Compatibility check

```bash
# GoLand (the local one when platformLocalPath is set)
./gradlew verifyPlugin -PplatformLocalPath="$HOME/Applications/GoLand.app"

# Also IntelliJ IDEA Ultimate (downloaded on first use)
./gradlew verifyPlugin -PverifyIdea=true -PplatformLocalPath="$HOME/Applications/GoLand.app"
```

Before lowering `pluginSinceBuild` in `gradle.properties`, run the verifier against that version.

### CI and releases

GitHub Actions (`.github/workflows/`):

| Workflow | When | What |
|---|---|---|
| `build.yml` | Push to `main`, pull requests | Builds the ZIP, runs all tests including the performance series, verifies against GoLand and IntelliJ IDEA Ultimate |
| `release.yml` | Push of a `v*` tag | Takes the version from the tag, updates `CHANGELOG.md`, tests and verifies, publishes to JetBrains Marketplace, creates a GitHub Release, commits the changelog back to `main` |

To release a new version, keep adding entries under `## [Unreleased]` in `CHANGELOG.md`, then push a tag:

```bash
git tag v1.0.1 && git push origin v1.0.1
```

Everything else comes from the tag:

- `version` and the plugin's `release-version` (`1.0.1` → `10`); `version` in `gradle.properties` is only used for local builds.
- `release-date`: the date of the first tag in the same major version (`v1.0.1` reuses the date of `v1.0.0`), as JetBrains licensing expects.
- `CHANGELOG.md`: `[Unreleased]` becomes `1.0.1`, and it is also used for the plugin's What's New and the GitHub Release notes.

Paid plugins cannot be `0.x`, so tags start at `v1.0.0`.

Publishing needs the `PUBLISH_TOKEN` repository secret (a JetBrains Marketplace token).

### Architecture

The UI packages only read from `GinRouteService`. The `analysis` package has no UI code.

| File | Role |
|---|---|
| `analysis/GinResolver.kt` | Core: interprocedural data-flow tracing (parameter ↔ call-site binding, return values, variables, fields, interfaces) |
| `analysis/GinRouteCollector.kt` | Finds candidate files via the word index and collects routes, with timing stats |
| `analysis/GinRouteService.kt` | Project-level cache, invalidated only when Go code changes |
| `analysis/GinRoute.kt`, `GinPaths.kt`, `GinPsi.kt` | Route model and index, gin-compatible path joining, Go PSI helpers |
| `ui/GinRoutesPanel.kt`, `GinRoutesToolWindowFactory.kt` | Gin Routes tool window |
| `hints/GinRouteInlayManager.kt`, `GinRouteInlayRenderer.kt`, `GinRouteInlayPopup.kt` | Inline hints: custom-drawn inlay, mouse handling and click menu |
| `endpoints/` | Built-in Endpoints and URL resolver integration (optional dependency on `com.intellij.microservices.ui`) |
| `GinIcons.kt`, `ui/GinUi.kt`, `GinBundle.kt` | Icons, shared UI helpers, UI strings |

## License

[Apache License 2.0](LICENSE). Copyright 2026 ghostbb.
