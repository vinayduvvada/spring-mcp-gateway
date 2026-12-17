package io.github.vinayduvvada.mcpgateway.federation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.ResourceAccessException;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import io.github.vinayduvvada.mcpgateway.config.GatewayProperties;
import io.github.vinayduvvada.mcpgateway.config.GatewayProperties.ProtocolMode;
import io.github.vinayduvvada.mcpgateway.config.GatewayProperties.UpstreamServer;

class UpstreamMcpClientTest {

  private HttpServer server;

  @AfterEach
  void stopServer() {
    if (server != null) {
      server.stop(0);
    }
  }

  private String startServer(com.sun.net.httpserver.HttpHandler handler) throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/mcp", handler);
    server.start();
    return "http://127.0.0.1:" + server.getAddress().getPort() + "/mcp";
  }

  private static UpstreamServer upstream(String url) {
    UpstreamServer upstream = new UpstreamServer();
    upstream.setId("weather");
    upstream.setBaseUrl(url);
    upstream.setTools(List.of("get_*"));
    return upstream;
  }

  private static String readBody(HttpExchange exchange) throws IOException {
    return new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
  }

  private static void respond(HttpExchange exchange, int status, String contentType, String body) throws IOException {
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", contentType);
    exchange.sendResponseHeaders(status, bytes.length);
    exchange.getResponseBody().write(bytes);
    exchange.close();
  }

  @Test
  void modernForwardInjectsEnvelopeAndDoesNotForwardAuthorizationByDefault() throws Exception {
    AtomicReference<String> seenBody = new AtomicReference<>();
    AtomicReference<String> seenAuth = new AtomicReference<>();
    AtomicReference<String> seenProtocol = new AtomicReference<>();
    String url = startServer(exchange -> {
      seenBody.set(readBody(exchange));
      seenAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
      seenProtocol.set(exchange.getRequestHeaders().getFirst("MCP-Protocol-Version"));
      respond(exchange, 200, "application/json",
          "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{\"content\":[]}}");
    });
    GatewayProperties properties = new GatewayProperties();
    UpstreamMcpClient client = new UpstreamMcpClient(properties);
    byte[] body = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\"get_forecast\",\"arguments\":{}}}"
        .getBytes(StandardCharsets.UTF_8);

    ResponseEntity<byte[]> response = client.forward(upstream(url),
        new UpstreamRequest("tools/call", "get_forecast", body, "Bearer secret", "2026-07-28"));

    assertThat(response.getStatusCode().value()).isEqualTo(200);
    assertThat(seenProtocol.get()).isEqualTo("2026-07-28");
    assertThat(seenAuth.get()).isNull();
    assertThat(seenBody.get()).contains("io.modelcontextprotocol/protocolVersion");
    assertThat(seenBody.get()).contains("io.modelcontextprotocol/clientCapabilities");
  }

  @Test
  void autoModeFallsBackToLegacySessionAndUnwrapsSse() throws Exception {
    List<String> methods = new CopyOnWriteArrayList<>();
    String url = startServer(exchange -> {
      String body = readBody(exchange);
      String method = exchange.getRequestHeaders().getFirst("Mcp-Method");
      methods.add(method);
      if ("initialize".equals(method)) {
        exchange.getResponseHeaders().set("Mcp-Session-Id", "session-1");
        respond(exchange, 200, "text/event-stream",
            "event: message\ndata: {\"jsonrpc\":\"2.0\",\"id\":\"x\",\"result\":{\"protocolVersion\":\"2025-03-26\",\"capabilities\":{},\"serverInfo\":{\"name\":\"legacy\",\"version\":\"1\"}}}\n\n");
      } else if ("notifications/initialized".equals(method)) {
        respond(exchange, 202, "application/json", "");
      } else if (!"session-1".equals(exchange.getRequestHeaders().getFirst("Mcp-Session-Id"))) {
        respond(exchange, 400, "application/json",
            "{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32600,\"message\":\"Bad Request: Missing session ID\"}}");
      } else {
        respond(exchange, 200, "text/event-stream",
            "event: message\ndata: {\"jsonrpc\":\"2.0\",\"method\":\"notifications/progress\",\"params\":{}}\n\n"
                + "event: message\ndata: {\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{\"content\":[{\"type\":\"text\",\"text\":\"ok\"}]}}\n\n");
      }
    });
    UpstreamMcpClient client = new UpstreamMcpClient(new GatewayProperties());
    byte[] body = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\"get_forecast\",\"arguments\":{}}}"
        .getBytes(StandardCharsets.UTF_8);

    ResponseEntity<byte[]> response = client.forward(upstream(url),
        new UpstreamRequest("tools/call", "get_forecast", body, null, "2026-07-28"));

    assertThat(response.getStatusCode().value()).isEqualTo(200);
    assertThat(new String(response.getBody(), StandardCharsets.UTF_8)).contains("\"text\":\"ok\"");
    assertThat(methods).containsExactly("tools/call", "initialize", "notifications/initialized", "tools/call");
  }

  @Test
  void upstreamHttpErrorIsPreservedWithoutThrowing() throws Exception {
    String url = startServer(exchange -> {
      readBody(exchange);
      respond(exchange, 429, "application/json",
          "{\"jsonrpc\":\"2.0\",\"id\":1,\"error\":{\"code\":-32000,\"message\":\"slow down\"}}");
    });
    UpstreamServer upstream = upstream(url);
    upstream.setProtocol(ProtocolMode.MODERN);
    UpstreamMcpClient client = new UpstreamMcpClient(new GatewayProperties());

    ResponseEntity<byte[]> response = client.forward(upstream,
        new UpstreamRequest("tools/call", "get_forecast",
            "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\"get_forecast\"}}"
                .getBytes(StandardCharsets.UTF_8), null, "2026-07-28"));

    assertThat(response.getStatusCode().value()).isEqualTo(429);
    assertThat(new String(response.getBody(), StandardCharsets.UTF_8)).contains("slow down");
  }

  @Test
  void readTimeoutIsEnforced() throws Exception {
    String url = startServer(exchange -> {
      readBody(exchange);
      try {
        Thread.sleep(700);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      respond(exchange, 200, "application/json", "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{}}");
    });
    GatewayProperties properties = new GatewayProperties();
    properties.getUpstream().setReadTimeout(Duration.ofMillis(100));
    UpstreamServer upstream = upstream(url);
    upstream.setProtocol(ProtocolMode.MODERN);
    UpstreamMcpClient client = new UpstreamMcpClient(properties);

    assertThatThrownBy(() -> client.forward(upstream,
        new UpstreamRequest("tools/list", null,
            "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\",\"params\":{}}".getBytes(StandardCharsets.UTF_8),
            null, "2026-07-28")))
        .isInstanceOf(ResourceAccessException.class);
  }

  @Test
  void oversizedUpstreamResponseIsRejected() throws Exception {
    String url = startServer(exchange -> {
      readBody(exchange);
      respond(exchange, 200, "application/json", "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{\"data\":\""
          + "x".repeat(500) + "\"}}");
    });
    GatewayProperties properties = new GatewayProperties();
    properties.setMaxUpstreamResponseBytes(128);
    UpstreamServer upstream = upstream(url);
    upstream.setProtocol(ProtocolMode.MODERN);
    UpstreamMcpClient client = new UpstreamMcpClient(properties);

    assertThatThrownBy(() -> client.forward(upstream,
        new UpstreamRequest("tools/list", null,
            "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\",\"params\":{}}".getBytes(StandardCharsets.UTF_8),
            null, "2026-07-28")))
        .isInstanceOf(UpstreamMcpClient.UpstreamResponseTooLargeException.class);
  }
}
