package io.github.vinayduvvada.mcpgateway.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class FederationIntegrationTest {

  private static HttpServer modern;
  private static HttpServer legacy;
  private static String modernUrl;
  private static String legacyUrl;
  private static int downPort;

  @Autowired
  private TestRestTemplate rest;

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) throws IOException {
    modern = start(FederationIntegrationTest::handleModern);
    legacy = start(FederationIntegrationTest::handleLegacy);
    modernUrl = "http://127.0.0.1:" + modern.getAddress().getPort() + "/mcp";
    legacyUrl = "http://127.0.0.1:" + legacy.getAddress().getPort() + "/mcp";
    HttpServer down = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    downPort = down.getAddress().getPort();
    down.start();
    down.stop(0);

    registry.add("mcp.gateway.security.enabled", () -> "false");
    registry.add("mcp.gateway.upstreams[0].id", () -> "modern");
    registry.add("mcp.gateway.upstreams[0].base-url", () -> modernUrl);
    registry.add("mcp.gateway.upstreams[0].protocol", () -> "MODERN");
    registry.add("mcp.gateway.upstreams[0].tools[0]", () -> "modern_*");
    registry.add("mcp.gateway.upstreams[1].id", () -> "legacy");
    registry.add("mcp.gateway.upstreams[1].base-url", () -> legacyUrl);
    registry.add("mcp.gateway.upstreams[1].protocol", () -> "LEGACY");
    registry.add("mcp.gateway.upstreams[1].tools[0]", () -> "legacy_*");
    registry.add("mcp.gateway.upstreams[2].id", () -> "down");
    registry.add("mcp.gateway.upstreams[2].base-url", () -> "http://127.0.0.1:" + downPort + "/mcp");
    registry.add("mcp.gateway.upstreams[2].tools[0]", () -> "down_*");
    registry.add("mcp.gateway.rbac[0].tool", () -> "modern_second");
    registry.add("mcp.gateway.rbac[0].roles[0]", () -> "admin");
    registry.add("mcp.gateway.rbac[1].tool", () -> "modern_*");
    registry.add("mcp.gateway.rbac[2].tool", () -> "legacy_*");
    registry.add("mcp.gateway.rbac[3].tool", () -> "down_*");
  }

  @AfterAll
  static void stopServers() {
    if (modern != null) {
      modern.stop(0);
    }
    if (legacy != null) {
      legacy.stop(0);
    }
  }

  private static HttpServer start(com.sun.net.httpserver.HttpHandler handler) throws IOException {
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.setExecutor(Executors.newCachedThreadPool());
    server.createContext("/mcp", handler);
    server.start();
    return server;
  }

  private static String body(HttpExchange exchange) throws IOException {
    return new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
  }

  private static void respond(HttpExchange exchange, int status, String type, String body) throws IOException {
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", type);
    if (bytes.length == 0) {
      exchange.sendResponseHeaders(status, -1);
    } else {
      exchange.sendResponseHeaders(status, bytes.length);
      exchange.getResponseBody().write(bytes);
    }
    exchange.close();
  }

  private static String tool(String name) {
    return "{\"name\":\"" + name + "\",\"description\":\"" + name
        + "\",\"inputSchema\":{\"type\":\"object\",\"properties\":{}}}";
  }

  private static void handleModern(HttpExchange exchange) throws IOException {
    String request = body(exchange);
    String method = exchange.getRequestHeaders().getFirst("Mcp-Method");
    if (!"2026-07-28".equals(exchange.getRequestHeaders().getFirst("MCP-Protocol-Version"))
        || !request.contains("io.modelcontextprotocol/protocolVersion")) {
      respond(exchange, 400, "application/json",
          "{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32020,\"message\":\"missing modern envelope\"}}");
      return;
    }
    if ("tools/list".equals(method) && request.contains("page2")) {
      respond(exchange, 200, "application/json",
          "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{\"resultType\":\"complete\",\"tools\":["
              + tool("modern_second") + "]}}");
    } else if ("tools/list".equals(method)) {
      respond(exchange, 200, "application/json",
          "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{\"resultType\":\"complete\",\"tools\":["
              + tool("modern_echo") + "],\"nextCursor\":\"page2\"}}");
    } else if ("tools/call".equals(method)) {
      respond(exchange, 200, "application/json",
          "{\"jsonrpc\":\"2.0\",\"id\":2,\"result\":{\"content\":[{\"type\":\"text\",\"text\":\"modern ok\"}],\"isError\":false}}");
    } else {
      respond(exchange, 404, "application/json",
          "{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32601,\"message\":\"method not found\"}}");
    }
  }

  private static void handleLegacy(HttpExchange exchange) throws IOException {
    String request = body(exchange);
    String method = exchange.getRequestHeaders().getFirst("Mcp-Method");
    if ("initialize".equals(method)) {
      exchange.getResponseHeaders().set("Mcp-Session-Id", "legacy-session-1");
      respond(exchange, 200, "text/event-stream",
          "event: message\ndata: {\"jsonrpc\":\"2.0\",\"id\":\"x\",\"result\":{\"protocolVersion\":\"2025-03-26\",\"capabilities\":{\"tools\":{}},\"serverInfo\":{\"name\":\"legacy\",\"version\":\"1\"}}}\n\n");
    } else if ("notifications/initialized".equals(method)) {
      respond(exchange, 202, "application/json", "");
    } else if (!"legacy-session-1".equals(exchange.getRequestHeaders().getFirst("Mcp-Session-Id"))) {
      respond(exchange, 400, "application/json",
          "{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32600,\"message\":\"Bad Request: Missing session ID\"}}");
    } else if ("tools/list".equals(method)) {
      respond(exchange, 200, "text/event-stream",
          "event: message\ndata: {\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{\"tools\":["
              + tool("legacy_echo") + "]}}\n\n");
    } else if ("tools/call".equals(method)) {
      respond(exchange, 200, "text/event-stream",
          "event: message\ndata: {\"jsonrpc\":\"2.0\",\"id\":3,\"result\":{\"content\":[{\"type\":\"text\",\"text\":\"legacy ok\"}],\"isError\":false}}\n\n");
    } else {
      respond(exchange, 404, "application/json",
          "{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32601,\"message\":\"method not found\"}}");
    }
  }

  private ResponseEntity<String> postMcp(String method, String toolName, String json) {
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    headers.set("Mcp-Method", method);
    if (toolName != null) {
      headers.set("Mcp-Name", toolName);
    }
    return rest.postForEntity("/mcp", new HttpEntity<>(json, headers), String.class);
  }

  @Test
  void toolsListMergesModernLegacyAndDownErrorAndFiltersProtectedTools() {
    ResponseEntity<String> response = postMcp("tools/list", null,
        "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\",\"params\":{}}");

    assertThat(response.getStatusCode().value()).isEqualTo(200);
    assertThat(response.getBody()).contains("modern_echo", "legacy_echo", "gateway-error:down");
    assertThat(response.getBody()).doesNotContain("modern_second");
  }

  @Test
  void toolsCallRoutesToModernAndLegacyUpstreams() {
    ResponseEntity<String> modernResponse = postMcp("tools/call", "modern_echo",
        "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\",\"params\":{\"name\":\"modern_echo\",\"arguments\":{}}}");
    ResponseEntity<String> legacyResponse = postMcp("tools/call", "legacy_echo",
        "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/call\",\"params\":{\"name\":\"legacy_echo\",\"arguments\":{}}}");

    assertThat(modernResponse.getStatusCode().value()).isEqualTo(200);
    assertThat(modernResponse.getBody()).contains("modern ok");
    assertThat(legacyResponse.getStatusCode().value()).isEqualTo(200);
    assertThat(legacyResponse.getBody()).contains("legacy ok");
  }

  @Test
  void catalogEndpointsAreServed() {
    assertThat(rest.getForEntity("/server-card.json", String.class).getStatusCode().value()).isEqualTo(200);
    ResponseEntity<String> catalog = rest.getForEntity("/.well-known/ai-catalog.json", String.class);
    assertThat(catalog.getStatusCode().value()).isEqualTo(200);
    assertThat(catalog.getBody()).contains("/mcp");
  }
}
