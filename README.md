# spring-mcp-gateway

[![CI](https://github.com/vinayduvvada/spring-mcp-gateway/actions/workflows/ci.yml/badge.svg)](https://github.com/vinayduvvada/spring-mcp-gateway/actions/workflows/ci.yml)
[![Maven Central](https://img.shields.io/maven-central/v/io.github.vinayduvvada/spring-mcp-gateway-starter.svg)](https://central.sonatype.com/artifact/io.github.vinayduvvada/spring-mcp-gateway-starter)
[![License](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)
[![Java](https://img.shields.io/badge/Java-17%2B-orange.svg)](pom.xml)
[![spring-mcp-gateway MCP server](https://glama.ai/mcp/servers/vinayduvvada/spring-mcp-gateway/badges/score.svg)](https://glama.ai/mcp/servers/vinayduvvada/spring-mcp-gateway)
[![Indexed on TensorBlock MCP Index](https://mcp-index.tensorblock.co/v1/servers/github-vinayduvvada-spring-mcp-gateway-e822c7f5/badge.svg)](https://www.tensorblock.co/mcp/servers/github-vinayduvvada-spring-mcp-gateway-e822c7f5)
[![Listed on mcpservers.org](https://mcpservers.org/badge.svg)](https://mcpservers.org/servers/vinayduvvada/spring-mcp-gateway)
[![M8ven Score](https://m8ven.ai/badge/mcp/vinayduvvada-spring-mcp-gateway-ddj289?v=045e62a753fbae0dd95de0f493399ce7)](https://m8ven.ai/mcp/vinayduvvada/spring-mcp-gateway-ddj289?s=readme)

<!-- mcp-name: io.github.vinayduvvada/spring-mcp-gateway -->

A Spring Boot starter that turns a Spring Boot application into an MCP gateway: one Streamable HTTP endpoint fronting multiple upstream MCP servers, with OAuth 2.1 resource server auth, per-tool RBAC, structured audit logging, and Server Card publishing.

The Python analogue is IBM ContextForge. This library fills the same gap for Java and Spring shops that already run Spring Boot services and do not want a Python sidecar in front of their MCP servers.

Status: 0.1.0, published to Maven Central on December 16, 2026. The source is public on GitHub and CI runs on JDK 17 and 21. Listed in the Official MCP Registry as `io.github.vinayduvvada/spring-mcp-gateway`, claimed on Glama with release 0.1.0, indexed on TensorBlock, and listed on mcpservers.org. See DISTRIBUTION.md for the publish checklist.

## What it does

- Federation: `POST /mcp` fronts every configured upstream MCP server over Streamable HTTP.
- Dual-era upstreams: modern stateless upstreams get the per-request protocol envelope and routing headers. Legacy session-based upstreams get an initialize handshake, a cached session, and SSE responses unwrapped to JSON. The default `AUTO` mode tries modern first and falls back to legacy only on a clear missing-session answer.
- Dual-era clients: modern clients can call `server/discover`, `tools/list`, and `tools/call`. Legacy clients can call `initialize` and `ping`, then use the same tools endpoints. Body-only clients work when routing headers are absent.
- Safe routing: when `Mcp-Method`, `Mcp-Name`, or `MCP-Protocol-Version` headers are present, they must agree with the JSON-RPC body. A header that names one tool while the body calls another is rejected before routing or RBAC.
- Merged tool list: `tools/list` fans out to all upstreams in parallel, follows upstream pagination, filters out tools an upstream does not own, hides tools the caller cannot access by default, deduplicates by name, and turns a failed upstream into a `gateway-error:<id>` tool entry instead of hiding healthy tools.
- Auth: OAuth 2.1 resource server JWT validation when `mcp.gateway.security.enabled` is true. Configure the issuer with `spring.security.oauth2.resourceserver.jwt.issuer-uri`. Security is off by default so the demo runs without an identity provider.
- Per-tool RBAC: rules map a tool pattern, exact name or prefix ending in `*`, to required roles or scopes. The first matching rule wins. A tool with no rule is denied by default. A rule with no roles and no scopes is public.
- Audit: one structured JSON line per MCP request on the `mcp.gateway.audit` logger, with caller, method, tool, upstream, decision, status, latency, and a SHA-256 hash of the request body. Argument values are never stored. Audit sink failures do not fail the MCP request.
- Discovery: `/server-card.json` serves the Server Card, `/.well-known/ai-catalog.json` serves the AI Catalog, and, when security is enabled, `/.well-known/oauth-protected-resource` serves OAuth protected resource metadata. The 401 challenge points clients at that metadata.

See SCOPE.md for what is in 0.1.0 and what is deliberately left for later.

## Quickstart

Requirements: Java 17 or newer, Spring Boot 3.3 or newer, Maven 3.8 or newer.

Add the starter to a Spring Boot application. The coordinates below are published on Maven Central.

```xml
<dependency>
  <groupId>io.github.vinayduvvada</groupId>
  <artifactId>spring-mcp-gateway-starter</artifactId>
  <version>0.1.0</version>
</dependency>
```

Gradle:

```groovy
implementation 'io.github.vinayduvvada:spring-mcp-gateway-starter:0.1.0'
```

No code is needed. Auto-configuration registers the gateway endpoint, catalog endpoints, routing, RBAC, audit logging, and the request-size filter. Every gateway bean backs off if the host application defines its own.

Configure upstreams and rules in `application.yml`:

```yaml
mcp:
  gateway:
    security:
      enabled: false
    upstreams:
      - id: weather
        base-url: http://localhost:9001/mcp
        protocol: AUTO
        tools:
          - get_forecast
          - get_alerts
      - id: search
        base-url: http://localhost:9002/mcp
        tools:
          - search_*
    rbac:
      - tool: get_*
      - tool: search_*
        roles:
          - mcp-user
    server-card:
      name: my-gateway
      description: Gateway fronting weather and search MCP servers.
      version: 0.1.0
```

Call it like an MCP client:

```bash
curl -X POST http://localhost:8080/mcp \
  -H 'Content-Type: application/json' \
  -H 'Accept: application/json, text/event-stream' \
  -H 'MCP-Protocol-Version: 2026-07-28' \
  -H 'Mcp-Method: tools/call' \
  -H 'Mcp-Name: get_forecast' \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"get_forecast","arguments":{"city":"Seattle"},"_meta":{"io.modelcontextprotocol/protocolVersion":"2026-07-28","io.modelcontextprotocol/clientCapabilities":{}}}}'
```

Simple clients may omit the routing headers and the `_meta` envelope. The gateway validates the body, authorizes the body tool name, and adds the envelope an upstream needs.

## Security model

Enable JWT auth with the standard Spring resource server property:

```yaml
mcp:
  gateway:
    security:
      enabled: true
spring:
  security:
    oauth2:
      resourceserver:
        jwt:
          issuer-uri: https://issuer.example.com/
```

The gateway security chain matches only `/mcp`, `/server-card.json`, `/.well-known/ai-catalog.json`, and `/.well-known/oauth-protected-resource`. Catalog and metadata endpoints are public. `/mcp` requires a valid bearer token when security is enabled.

Roles and scopes are read from common JWT claim shapes: `scope` and `scp` become scopes, `roles` and `role` become roles, and Keycloak `realm_access.roles` and `resource_access.*.roles` become roles. RBAC rules then match those roles and scopes per tool.

Caller bearer tokens are not forwarded to upstreams by default. Set `mcp.gateway.security.forward-authorization=true` only when every upstream is trusted to receive the caller's token and validates it for its own audience. For per-upstream credentials, prefer static upstream headers from your secret manager.

If the host application already defines a `SecurityFilterChain` bean, the gateway chain backs off and the host chain owns authentication for `/mcp`. Per-tool RBAC still runs in the gateway. Make sure the host chain authenticates `/mcp` before relying on protected tools.

Set `mcp.gateway.server-card.public-base-url` in production, for example `https://gateway.example.com`. It keeps Server Card, catalog, and OAuth metadata URLs stable behind proxies and prevents request host headers from shaping published URLs.

## Configuration reference

| Property | Default | Meaning |
|---|---|---|
| `mcp.gateway.enabled` | `true` | Turn the whole auto-configuration off. |
| `mcp.gateway.protocol-version` | `2026-07-28` | Modern protocol version spoken to modern upstreams. Only this value is supported in 0.1.0. |
| `mcp.gateway.max-request-bytes` | `1048576` | Maximum `POST /mcp` body size. Larger requests get HTTP 413. |
| `mcp.gateway.max-upstream-response-bytes` | `5242880` | Maximum upstream response body size read by the gateway. |
| `mcp.gateway.upstreams[].id` | required | Stable upstream id used in audit logs and error entries. |
| `mcp.gateway.upstreams[].base-url` | required | Absolute http or https MCP endpoint URL, without user info, query, or fragment. |
| `mcp.gateway.upstreams[].protocol` | `AUTO` | `AUTO`, `MODERN`, or `LEGACY` upstream protocol handling. |
| `mcp.gateway.upstreams[].tools` | required | Exact tool names or trailing-wildcard patterns this upstream owns. |
| `mcp.gateway.upstreams[].headers` | empty | Static headers sent to this upstream, for example an API key header. Gateway-managed MCP headers cannot be overridden. |
| `mcp.gateway.rbac[].tool` | required | Exact tool name or trailing-wildcard pattern. First match wins. |
| `mcp.gateway.rbac[].roles` | empty | Roles that satisfy the rule. Any one role is enough. |
| `mcp.gateway.rbac[].scopes` | empty | Scopes that satisfy the rule. Any one scope is enough. |
| `mcp.gateway.security.enabled` | `false` | Require JWT bearer auth on `/mcp`. |
| `mcp.gateway.security.forward-authorization` | `false` | Forward the caller Authorization header to upstreams. Leave off unless upstreams are trusted token audiences. |
| `mcp.gateway.security.filter-tools-list-by-access` | `true` | Hide tools from `tools/list` when the caller cannot call them. |
| `mcp.gateway.upstream.connect-timeout` | `2s` | Upstream connect timeout. |
| `mcp.gateway.upstream.read-timeout` | `30s` | Upstream read timeout. |
| `mcp.gateway.upstream.max-tools-list-pages` | `20` | Maximum `tools/list` pages followed per upstream. |
| `mcp.gateway.upstream.max-tools` | `1000` | Maximum merged tools returned by one `tools/list`. |
| `mcp.gateway.upstream.use-system-proxy` | `false` | Use JVM system proxy settings for upstream calls. Direct connections are the default. |
| `mcp.gateway.server-card.name` | `spring-mcp-gateway` | Published gateway name. |
| `mcp.gateway.server-card.description` | built in | Published gateway description. |
| `mcp.gateway.server-card.version` | `0.1.0` | Published gateway version. |
| `mcp.gateway.server-card.public-base-url` | unset | Public base URL for catalog and metadata links. |
| `mcp.gateway.audit.enabled` | `true` | Write structured audit lines. |
| `mcp.gateway.audit.log-arguments-hash` | `true` | Include the SHA-256 request body hash in audit lines. |

Invalid configuration fails fast at startup: duplicate upstream ids, the same exact tool declared by two upstreams, invalid tool patterns, unsafe upstream URLs, non-positive limits or timeouts, and attempts to override gateway-managed headers are all rejected.

## Demo

The `gateway-demo` module runs the gateway on port 8080. Its configured upstreams are examples on ports 9001 and 9002. Point them at real MCP servers, or use the repeatable real-upstream example in `examples/real-upstream`.

```bash
mvn -B clean verify
java -jar gateway-demo/target/spring-mcp-gateway-demo-0.1.0.jar
```

Then:

```bash
curl http://localhost:8080/server-card.json
curl http://localhost:8080/.well-known/ai-catalog.json
curl -X POST http://localhost:8080/mcp \
  -H 'Content-Type: application/json' \
  -H 'Mcp-Method: tools/list' \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}'
```

A `Dockerfile` is included for a runnable demo image, published as `ghcr.io/vinayduvvada/spring-mcp-gateway:0.1.0` for linux/amd64 and linux/arm64. Run it with `docker run -p 8080:8080 ghcr.io/vinayduvvada/spring-mcp-gateway:0.1.0`.

## Architecture

```text
gateway-demo            Runnable demo app (starter + application.yml)
gateway-starter         One-dependency starter (core + web + oauth2 resource server)
gateway-core            The library
  config/               Properties, auto-configuration, security chains, request-size filter
  routing/              McpRouteResolver and McpHeaderCodec
  security/             ToolAccessChecker and CallerIdentity
  federation/           GatewayController (POST /mcp) and UpstreamMcpClient
  audit/                AuditLogger and AuditRecord
  catalog/              Server Card, AI Catalog, OAuth protected resource metadata
```

Request flow for `tools/call`:

1. The request-size filter caps the body before the controller reads it.
2. `GatewayController` parses the JSON-RPC body and checks that routing headers, when present, agree with the body.
3. `McpRouteResolver` finds the upstream that owns the body tool name. Unknown tools get a JSON-RPC error.
4. `ToolAccessChecker` checks the caller against the first matching RBAC rule. Denied calls get HTTP 403.
5. `UpstreamMcpClient` applies the upstream protocol mode, timeouts, static headers, and response-size cap. Transport and protocol failures become safe HTTP 502 JSON-RPC errors without leaking upstream URLs or exception messages. Upstream HTTP error statuses and JSON-RPC error bodies are preserved.
6. `AuditLogger` writes one JSON line with the outcome.

## Building and testing

```bash
mvn -B clean verify
```

Tests cover routing, RBAC, audit logging, Server Card generation, configuration validation, JWT claim mapping, upstream timeouts and response caps, legacy SSE unwrapping, header and body mismatch rejection, federation against faithful modern and legacy in-process upstreams plus a down upstream, and JWT auth end to end against a stub OIDC issuer serving a real JWKS with signed tokens.

## Adoption

Adoption numbers are tracked in ADOPTION.md with a source and date for every number. The tables stay empty until the library is published and real numbers exist.

## License

Apache License 2.0. See LICENSE.
