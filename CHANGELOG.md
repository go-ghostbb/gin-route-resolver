<!-- Keep a Changelog guide -> https://keepachangelog.com -->

# Gin Route Resolver Changelog

## Unreleased

## 1.0.0 - 2026-12-17

### Added

- Resolve the real path of every gin route, including all `Group()` prefixes, across functions and packages:
  parameters, return values, struct fields, interface methods and closures
- Gin Routes tool window
- Inline route hints at the end of each registration line; click to copy the path, URL or a cURL command
- *Gin* framework in the built-in Endpoints tool window, and gin route resolution in URL search and the HTTP Client
- Interface calls are matched to implementations by type, not by method name
- Analysis statistics in idea.log and in the tool window status tooltip
- Pro: generate IntelliJ HTTP Client requests from swag annotations (plain format when there are none),
  also in the HTTP Client tab of the Endpoints tool window
- Pro: inspection for duplicate and conflicting routes
- Pro: full middleware chain of each route
- Integration and performance tests
