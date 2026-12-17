# Changelog

All notable changes to spring-mcp-gateway are recorded here. The format follows Keep a Changelog, and versions follow Semantic Versioning.

## 0.1.0 - 2026-12-16

Published to Maven Central on December 16, 2026: `io.github.vinayduvvada:spring-mcp-gateway`, `io.github.vinayduvvada:spring-mcp-gateway-core`, and `io.github.vinayduvvada:spring-mcp-gateway-starter`.

### Added

- Spring Boot starter and core library for MCP gateway federation over Streamable HTTP.
- Modern stateless upstream support with protocol envelope injection and routing headers.
- Legacy session-based upstream support with initialize handshake, cached sessions, and SSE unwrapping.
- `AUTO` upstream protocol mode with single legacy fallback on a clear missing-session answer.
- Modern `server/discover`, legacy `initialize` and `ping`, and body-only client support.
- OAuth 2.1 resource server JWT auth with common role and scope claim mapping, including Keycloak realm and resource roles.
- OAuth protected resource metadata and resource metadata in the 401 challenge.
- Per-tool RBAC with exact and trailing-wildcard patterns, first match wins, deny by default.
- Merged `tools/list` with parallel fan-out, pagination, ownership and access filtering, deduplication, caps, and per-upstream error entries.
- Header and body agreement validation, malformed JSON-RPC handling, request and response size limits, upstream timeouts, static upstream headers, and fail-fast configuration validation.
- Structured audit JSON lines with SHA-256 request body hash and no argument values.
- Server Card and AI Catalog endpoints with configurable public base URL.
- Runnable demo, Dockerfile, real-upstream example, CI workflow, and Maven Central release engineering with source and javadoc jars and a release-only GPG profile.

### Security

- Caller Authorization headers are not forwarded to upstreams by default.
- Upstream failures return safe gateway errors without leaking upstream URLs or exception messages.
- Gateway security chains match only gateway paths and back off when the host application defines its own `SecurityFilterChain`.
