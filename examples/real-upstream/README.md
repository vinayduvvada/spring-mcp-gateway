# Real upstream example

This example runs a real MCP server built on the official MCP Python SDK, then points the gateway demo at it plus one down upstream. It verifies merged `tools/list`, routed `tools/call`, and the graceful `gateway-error:<id>` entry.

## Run the upstream

```bash
python3 -m venv /tmp/mcp-venv
/tmp/mcp-venv/bin/pip install mcp
/tmp/mcp-venv/bin/python examples/real-upstream/weather_server.py
```

The server listens on `http://127.0.0.1:19001/mcp` and exposes `get_forecast` and `get_alerts`.

## Run the gateway demo against it

From the repository root, in another terminal:

```bash
mvn -B clean verify
java -jar gateway-demo/target/spring-mcp-gateway-demo-0.1.0.jar \
  --server.port=18080 \
  --mcp.gateway.upstreams[0].id=weather \
  --mcp.gateway.upstreams[0].base-url=http://127.0.0.1:19001/mcp \
  --mcp.gateway.upstreams[0].tools[0]=get_forecast \
  --mcp.gateway.upstreams[0].tools[1]=get_alerts \
  --mcp.gateway.upstreams[1].id=down \
  --mcp.gateway.upstreams[1].base-url=http://127.0.0.1:19099/mcp \
  --mcp.gateway.upstreams[1].tools[0]=search_* \
  --mcp.gateway.rbac[0].tool=get_* \
  --mcp.gateway.rbac[1].tool=search_*
```

## Call the gateway

```bash
curl http://127.0.0.1:18080/server-card.json
curl http://127.0.0.1:18080/.well-known/ai-catalog.json
curl -X POST http://127.0.0.1:18080/mcp \
  -H 'Content-Type: application/json' \
  -H 'Mcp-Method: tools/list' \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}'
curl -X POST http://127.0.0.1:18080/mcp \
  -H 'Content-Type: application/json' \
  -H 'MCP-Protocol-Version: 2026-07-28' \
  -H 'Mcp-Method: tools/call' \
  -H 'Mcp-Name: get_forecast' \
  -d '{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"get_forecast","arguments":{"city":"Seattle"},"_meta":{"io.modelcontextprotocol/protocolVersion":"2026-07-28","io.modelcontextprotocol/clientCapabilities":{}}}}'
```

Expected result: `tools/list` contains `get_forecast`, `get_alerts`, and `gateway-error:down`. The `tools/call` response contains the forecast result from the Python server.

To exercise the legacy path, set `--mcp.gateway.upstreams[0].protocol=LEGACY` on the gateway command and repeat the calls. The default `AUTO` mode already covers both, and the integration tests cover the legacy session flow against a faithful in-process upstream.
