# Scope

## In 0.1.0

- Streamable HTTP federation of upstream MCP servers behind one `POST /mcp` endpoint.
- Modern stateless upstream support with the per-request protocol envelope and routing headers.
- Legacy session-based upstream support with initialize handshake, cached sessions, initialized notification, and SSE response unwrapping.
- `AUTO` upstream mode that falls back to legacy only on a clear missing-session answer, so ambiguous failures are not retried and tool side effects are not duplicated by the gateway.
- Modern client `server/discover`, legacy client `initialize` and `ping`, notifications with HTTP 202, and body-only clients without routing headers.
- Header and body agreement checks for method, tool name, and protocol version.
- OAuth 2.1 resource server JWT auth, off by default, on with `mcp.gateway.security.enabled`.
- OAuth protected resource metadata and a 401 challenge that points to it.
- Per-tool RBAC by role and scope, with exact and wildcard tool patterns. Deny by default.
- `tools/list` fan-out with pagination, ownership filtering, caller-access filtering, deduplication, caps, and per-upstream error entries.
- Request and upstream response size limits, upstream connect and read timeouts, and fail-fast configuration validation.
- Structured audit log, one JSON line per MCP request, with a request body hash instead of argument values.
- Server Card publishing, `/.well-known/ai-catalog.json`, and a runnable demo.
- Auto-configuration starter so a Spring Boot app adopts the gateway as one dependency.

## Not in 0.1.0

- Resources, prompts, sampling, elicitation, subscriptions, and server-initiated notifications. `GET /mcp` returns 405.
- MCP Tasks extension.
- Cedar or OPA policy enforcement. Per-tool RBAC covers the 0.1.0 policy surface.
- Rate limiting, quotas, and circuit breakers.
- Tool-result caching.
- A UI or admin console. Configuration is properties only.
- Multi-tenancy and per-tenant isolation.
- Audit export to OpenTelemetry or SIEM systems. The audit log is a JSON line on a dedicated logger, ready for existing log pipelines.
- Dynamic upstream discovery. Upstreams and owned tools are configured explicitly.
- Registry publication. Maven Central, GitHub, MCP Registry, and awesome-list submission are owner decisions prepared in DISTRIBUTION.md, not part of the build.

## Non-goals

- A fork of IBM ContextForge. This is a Spring native starter that cites ContextForge as the Python precedent.
- Another agent framework. This is a gateway, not an agent runtime.
- A general API gateway. It federates MCP tools over Streamable HTTP and leaves general HTTP routing to Spring Cloud Gateway or similar tools.
