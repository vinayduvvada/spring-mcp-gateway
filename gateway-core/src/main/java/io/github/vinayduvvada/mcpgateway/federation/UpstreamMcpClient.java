package io.github.vinayduvvada.mcpgateway.federation;

import java.io.IOException;
import java.io.InputStream;
import java.net.Proxy;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import io.github.vinayduvvada.mcpgateway.config.GatewayProperties;
import io.github.vinayduvvada.mcpgateway.config.GatewayProperties.ProtocolMode;
import io.github.vinayduvvada.mcpgateway.config.GatewayProperties.UpstreamServer;
import io.github.vinayduvvada.mcpgateway.routing.McpHeaderCodec;

/**
 * Forwards MCP requests to upstream servers over Streamable HTTP. Modern upstreams get
 * the per-request protocol envelope and routing headers. Legacy upstreams get an
 * initialize handshake, a cached session, and SSE responses unwrapped to JSON. In
 * AUTO mode a clear missing-session answer triggers the legacy path once.
 */
public class UpstreamMcpClient {

  private static final String LEGACY_PROTOCOL_VERSION = "2025-03-26";
  private static final int MAX_CACHED_SESSIONS = 1000;

  private final RestClient restClient;
  private final GatewayProperties properties;
  private final ObjectMapper mapper = new ObjectMapper();
  private final Map<String, ProtocolMode> resolvedModes = new ConcurrentHashMap<>();
  private final Map<String, SessionState> sessions = new ConcurrentHashMap<>();
  private final Map<String, Object> sessionLocks = new ConcurrentHashMap<>();

  public UpstreamMcpClient() {
    this(new GatewayProperties());
  }

  public UpstreamMcpClient(GatewayProperties properties) {
    this(defaultRestClient(properties), properties);
  }

  public UpstreamMcpClient(RestClient restClient) {
    this(restClient, new GatewayProperties());
  }

  public UpstreamMcpClient(RestClient restClient, GatewayProperties properties) {
    this.restClient = restClient;
    this.properties = properties == null ? new GatewayProperties() : properties;
  }

  private static RestClient defaultRestClient(GatewayProperties properties) {
    GatewayProperties effective = properties == null ? new GatewayProperties() : properties;
    SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
    requestFactory.setConnectTimeout(effective.getUpstream().getConnectTimeout());
    requestFactory.setReadTimeout(effective.getUpstream().getReadTimeout());
    if (!effective.getUpstream().isUseSystemProxy()) {
      requestFactory.setProxy(Proxy.NO_PROXY);
    }
    return RestClient.builder().requestFactory(requestFactory).build();
  }

  public ResponseEntity<byte[]> forward(UpstreamServer upstream, String method, String toolName,
      byte[] body, String authorization) {
    return forward(upstream, new UpstreamRequest(method, toolName, body, authorization,
        properties.getProtocolVersion()));
  }

  public ResponseEntity<byte[]> forwardToolsList(UpstreamServer upstream, byte[] body, String authorization) {
    return forward(upstream, "tools/list", null, body, authorization);
  }

  /**
   * Forward one request, applying the upstream protocol mode and response limits.
   */
  public ResponseEntity<byte[]> forward(UpstreamServer upstream, UpstreamRequest request) {
    ProtocolMode configured = upstream.getProtocol() == null ? ProtocolMode.AUTO : upstream.getProtocol();
    String modeKey = upstreamKey(upstream);
    ProtocolMode mode = configured == ProtocolMode.AUTO
        ? resolvedModes.getOrDefault(modeKey, ProtocolMode.AUTO)
        : configured;
    if (mode == ProtocolMode.LEGACY) {
      return forwardLegacy(upstream, request, false);
    }
    RawResponse modern = send(upstream, request, modernBody(request), properties.getProtocolVersion(), null);
    if (configured == ProtocolMode.AUTO && isMissingSession(modern)) {
      resolvedModes.put(modeKey, ProtocolMode.LEGACY);
      return forwardLegacy(upstream, request, true);
    }
    if (configured == ProtocolMode.AUTO && modern.status().is2xxSuccessful()) {
      resolvedModes.put(modeKey, ProtocolMode.MODERN);
    }
    return normalize(upstream, request, modern);
  }

  private ResponseEntity<byte[]> forwardLegacy(UpstreamServer upstream, UpstreamRequest request,
      boolean alreadyRetried) {
    SessionState session = session(upstream, request.authorization());
    RawResponse response = send(upstream, request, legacyBody(request), session.protocolVersion(),
        session.sessionId());
    if (!alreadyRetried && isMissingSession(response)) {
      sessions.remove(sessionKey(upstream, request.authorization()));
      return forwardLegacy(upstream, request, true);
    }
    return normalize(upstream, request, response);
  }

  private SessionState session(UpstreamServer upstream, String authorization) {
    String key = sessionKey(upstream, authorization);
    SessionState existing = sessions.get(key);
    if (existing != null) {
      existing.touch();
      return existing;
    }
    Object lock = sessionLocks.computeIfAbsent(key, ignored -> new Object());
    synchronized (lock) {
      existing = sessions.get(key);
      if (existing != null) {
        existing.touch();
        return existing;
      }
      SessionState created = initializeLegacySession(upstream, authorization);
      evictSessionsIfNeeded();
      sessions.put(key, created);
      return created;
    }
  }

  private SessionState initializeLegacySession(UpstreamServer upstream, String authorization) {
    String id = "gateway-init-" + UUID.randomUUID();
    ObjectNode body = mapper.createObjectNode();
    body.put("jsonrpc", "2.0");
    body.put("id", id);
    body.put("method", "initialize");
    ObjectNode params = body.putObject("params");
    params.put("protocolVersion", LEGACY_PROTOCOL_VERSION);
    params.putObject("capabilities");
    ObjectNode clientInfo = params.putObject("clientInfo");
    clientInfo.put("name", "spring-mcp-gateway");
    clientInfo.put("version", properties.getServerCard().getVersion());
    UpstreamRequest initialize = new UpstreamRequest("initialize", null, write(body), authorization,
        LEGACY_PROTOCOL_VERSION);
    RawResponse response = send(upstream, initialize, write(body), LEGACY_PROTOCOL_VERSION, null);
    JsonNode message = parseMessage(upstream, initialize, response);
    if (!response.status().is2xxSuccessful() || message == null || !message.has("result")) {
      throw new UpstreamProtocolException(
          "Upstream " + upstream.getId() + " rejected the legacy initialize handshake with HTTP "
              + response.status().value());
    }
    String negotiated = message.path("result").path("protocolVersion").asText(LEGACY_PROTOCOL_VERSION);
    String sessionId = response.headers().getFirst("Mcp-Session-Id");
    ObjectNode notification = mapper.createObjectNode();
    notification.put("jsonrpc", "2.0");
    notification.put("method", "notifications/initialized");
    notification.putObject("params");
    UpstreamRequest initialized = new UpstreamRequest("notifications/initialized", null, write(notification),
        authorization, negotiated);
    try {
      send(upstream, initialized, write(notification), negotiated, sessionId);
    } catch (RuntimeException ignored) {
      // Some legacy servers do not require the initialized notification.
    }
    return new SessionState(sessionId, negotiated);
  }

  private RawResponse send(UpstreamServer upstream, UpstreamRequest request, byte[] body,
      String protocolVersion, String sessionId) {
    return restClient.post()
        .uri(upstream.getBaseUrl())
        .contentType(MediaType.APPLICATION_JSON)
        .accept(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM)
        .headers(headers -> {
          upstream.getHeaders().forEach(headers::set);
          headers.set("Mcp-Method", McpHeaderCodec.encode(request.method()));
          if (request.toolName() != null) {
            headers.set("Mcp-Name", McpHeaderCodec.encode(request.toolName()));
          }
          if (protocolVersion != null) {
            headers.set("MCP-Protocol-Version", protocolVersion);
          }
          if (sessionId != null && !sessionId.isBlank()) {
            headers.set("Mcp-Session-Id", sessionId);
          }
          if (properties.getSecurity().isForwardAuthorization()
              && request.authorization() != null && !request.authorization().isBlank()) {
            headers.set(HttpHeaders.AUTHORIZATION, request.authorization());
          }
        })
        .body(body == null ? new byte[0] : body)
        .exchange((clientRequest, clientResponse) -> {
          HttpStatusCode status = clientResponse.getStatusCode();
          HttpHeaders headers = new HttpHeaders();
          headers.putAll(clientResponse.getHeaders());
          byte[] responseBody = readCapped(clientResponse.getBody(), properties.getMaxUpstreamResponseBytes(),
              upstream.getId());
          return new RawResponse(status, headers, responseBody);
        }, false);
  }

  private byte[] readCapped(InputStream input, int limit, String upstreamId) throws IOException {
    if (input == null) {
      return new byte[0];
    }
    byte[] body = input.readNBytes(limit + 1);
    if (body.length > limit) {
      throw new UpstreamResponseTooLargeException(upstreamId, limit);
    }
    return body;
  }

  private ResponseEntity<byte[]> normalize(UpstreamServer upstream, UpstreamRequest request, RawResponse raw) {
    if (raw.body().length == 0) {
      return ResponseEntity.status(raw.status()).build();
    }
    JsonNode message = parseMessage(upstream, request, raw);
    if (message == null) {
      throw new UpstreamProtocolException(
          "Upstream " + upstream.getId() + " returned a response that is not a JSON-RPC message");
    }
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    String retryAfter = raw.headers().getFirst(HttpHeaders.RETRY_AFTER);
    if (retryAfter != null) {
      headers.set(HttpHeaders.RETRY_AFTER, retryAfter);
    }
    return new ResponseEntity<>(write(message), headers, raw.status());
  }

  private JsonNode parseMessage(UpstreamServer upstream, UpstreamRequest request, RawResponse raw) {
    if (raw.body().length == 0) {
      return null;
    }
    String contentType = raw.headers().getFirst(HttpHeaders.CONTENT_TYPE);
    try {
      if (contentType != null && contentType.toLowerCase().contains("text/event-stream")) {
        return parseSse(request, raw.body());
      }
      JsonNode parsed = mapper.readTree(raw.body());
      return parsed != null && parsed.isObject() ? parsed : null;
    } catch (IOException e) {
      throw new UpstreamProtocolException(
          "Upstream " + upstream.getId() + " returned malformed JSON", e);
    }
  }

  private JsonNode parseSse(UpstreamRequest request, byte[] body) throws IOException {
    String text = new String(body, StandardCharsets.UTF_8);
    JsonNode requestId = requestId(request.body());
    JsonNode lastResponse = null;
    StringBuilder data = new StringBuilder();
    for (String line : text.split("\\R")) {
      if (line.isBlank()) {
        JsonNode message = parseSseData(data.toString());
        data.setLength(0);
        if (message != null && (message.has("result") || message.has("error"))) {
          if (requestId == null || requestId.equals(message.get("id"))) {
            return message;
          }
          lastResponse = message;
        }
      } else if (line.startsWith("data:")) {
        if (!data.isEmpty()) {
          data.append('\n');
        }
        data.append(line.substring("data:".length()).trim());
      }
    }
    JsonNode message = parseSseData(data.toString());
    if (message != null && (message.has("result") || message.has("error"))) {
      if (requestId == null || requestId.equals(message.get("id"))) {
        return message;
      }
      lastResponse = message;
    }
    return lastResponse;
  }

  private JsonNode parseSseData(String data) throws IOException {
    if (data == null || data.isBlank() || "[DONE]".equals(data.trim())) {
      return null;
    }
    JsonNode parsed = mapper.readTree(data);
    return parsed != null && parsed.isObject() ? parsed : null;
  }

  private JsonNode requestId(byte[] body) {
    if (body == null || body.length == 0) {
      return null;
    }
    try {
      JsonNode root = mapper.readTree(body);
      return root == null ? null : root.get("id");
    } catch (IOException e) {
      return null;
    }
  }

  private byte[] modernBody(UpstreamRequest request) {
    ObjectNode root = requestObject(request);
    ObjectNode params = paramsObject(root);
    ObjectNode meta = params.has("_meta") && params.get("_meta").isObject()
        ? (ObjectNode) params.get("_meta")
        : params.putObject("_meta");
    meta.put("io.modelcontextprotocol/protocolVersion", properties.getProtocolVersion());
    if (!meta.has("io.modelcontextprotocol/clientCapabilities")) {
      meta.putObject("io.modelcontextprotocol/clientCapabilities");
    }
    if (!meta.has("io.modelcontextprotocol/clientInfo")) {
      ObjectNode clientInfo = meta.putObject("io.modelcontextprotocol/clientInfo");
      clientInfo.put("name", "spring-mcp-gateway");
      clientInfo.put("version", properties.getServerCard().getVersion());
    }
    return write(root);
  }

  private byte[] legacyBody(UpstreamRequest request) {
    ObjectNode root = requestObject(request);
    ObjectNode params = paramsObject(root);
    if (params.has("_meta") && params.get("_meta").isObject()) {
      ObjectNode meta = (ObjectNode) params.get("_meta");
      meta.remove("io.modelcontextprotocol/protocolVersion");
      meta.remove("io.modelcontextprotocol/clientCapabilities");
      meta.remove("io.modelcontextprotocol/clientInfo");
      if (meta.isEmpty()) {
        params.remove("_meta");
      }
    }
    return write(root);
  }

  private ObjectNode requestObject(UpstreamRequest request) {
    ObjectNode root;
    if (request.body() == null || request.body().length == 0) {
      root = mapper.createObjectNode();
    } else {
      try {
        JsonNode parsed = mapper.readTree(request.body());
        root = parsed != null && parsed.isObject() ? (ObjectNode) parsed.deepCopy() : mapper.createObjectNode();
      } catch (IOException e) {
        root = mapper.createObjectNode();
      }
    }
    root.put("jsonrpc", "2.0");
    if (!root.has("id")) {
      root.put("id", "gateway-" + UUID.randomUUID());
    }
    root.put("method", request.method());
    ObjectNode params = paramsObject(root);
    if ("tools/call".equals(request.method()) && request.toolName() != null) {
      params.put("name", request.toolName());
      if (!params.has("arguments")) {
        params.putObject("arguments");
      }
    }
    return root;
  }

  private ObjectNode paramsObject(ObjectNode root) {
    if (!root.has("params") || !root.get("params").isObject()) {
      return root.putObject("params");
    }
    return (ObjectNode) root.get("params");
  }

  private boolean isMissingSession(RawResponse response) {
    if (response.status().value() != 400 && response.status().value() != 404) {
      return false;
    }
    String body = new String(response.body(), StandardCharsets.UTF_8).toLowerCase();
    return body.contains("missing session") || body.contains("session not found")
        || body.contains("invalid session") || body.contains("initialize first")
        || body.contains("not initialized");
  }

  private String upstreamKey(UpstreamServer upstream) {
    return upstream.getId() + "\n" + upstream.getBaseUrl();
  }

  private String sessionKey(UpstreamServer upstream, String authorization) {
    String authPart = properties.getSecurity().isForwardAuthorization() && authorization != null
        ? sha256(authorization)
        : "anonymous";
    return upstreamKey(upstream) + "\n" + authPart;
  }

  private String sha256(String value) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
          .digest(value.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is required", e);
    }
  }

  private void evictSessionsIfNeeded() {
    while (sessions.size() >= MAX_CACHED_SESSIONS) {
      String oldest = null;
      Instant oldestUse = Instant.MAX;
      for (Map.Entry<String, SessionState> entry : sessions.entrySet()) {
        if (entry.getValue().lastUsed().isBefore(oldestUse)) {
          oldest = entry.getKey();
          oldestUse = entry.getValue().lastUsed();
        }
      }
      if (oldest == null) {
        return;
      }
      sessions.remove(oldest);
      sessionLocks.remove(oldest);
    }
  }

  private byte[] write(JsonNode node) {
    try {
      return mapper.writeValueAsBytes(node);
    } catch (IOException e) {
      throw new IllegalStateException("Failed to serialize MCP message", e);
    }
  }

  private record RawResponse(HttpStatusCode status, HttpHeaders headers, byte[] body) {
  }

  private static class SessionState {
    private final String sessionId;
    private final String protocolVersion;
    private volatile Instant lastUsed = Instant.now();

    SessionState(String sessionId, String protocolVersion) {
      this.sessionId = sessionId;
      this.protocolVersion = protocolVersion;
    }

    String sessionId() {
      return sessionId;
    }

    String protocolVersion() {
      return protocolVersion;
    }

    Instant lastUsed() {
      return lastUsed;
    }

    void touch() {
      lastUsed = Instant.now();
    }
  }

  /**
   * Raised when an upstream response crosses the configured size limit.
   */
  public static class UpstreamResponseTooLargeException extends RuntimeException {
    public UpstreamResponseTooLargeException(String upstreamId, int limit) {
      super("Upstream " + upstreamId + " response exceeds " + limit + " bytes");
    }
  }

  /**
   * Raised when an upstream does not speak the expected MCP protocol shape.
   */
  public static class UpstreamProtocolException extends RuntimeException {
    public UpstreamProtocolException(String message) {
      super(message);
    }

    public UpstreamProtocolException(String message, Throwable cause) {
      super(message, cause);
    }
  }
}
