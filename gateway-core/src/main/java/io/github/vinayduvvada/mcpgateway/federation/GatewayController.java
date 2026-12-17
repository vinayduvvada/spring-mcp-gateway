package io.github.vinayduvvada.mcpgateway.federation;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import io.github.vinayduvvada.mcpgateway.audit.AuditLogger;
import io.github.vinayduvvada.mcpgateway.audit.AuditRecord;
import io.github.vinayduvvada.mcpgateway.config.GatewayJwtAuthenticationConverter;
import io.github.vinayduvvada.mcpgateway.config.GatewayProperties;
import io.github.vinayduvvada.mcpgateway.config.GatewayProperties.UpstreamServer;
import io.github.vinayduvvada.mcpgateway.config.GatewayRequestSizeFilter;
import io.github.vinayduvvada.mcpgateway.routing.McpHeaderCodec;
import io.github.vinayduvvada.mcpgateway.routing.McpRouteResolver;
import io.github.vinayduvvada.mcpgateway.routing.RouteResolution;
import io.github.vinayduvvada.mcpgateway.security.AccessDecision;
import io.github.vinayduvvada.mcpgateway.security.CallerIdentity;
import io.github.vinayduvvada.mcpgateway.security.ToolAccessChecker;
import jakarta.annotation.PreDestroy;

/**
 * The single gateway endpoint. Routing headers are the fast path, and the JSON-RPC
 * body is validated against them so a caller cannot route or authorize one tool while
 * asking an upstream to run another.
 */
@RestController
public class GatewayController {

  private static final Set<String> LEGACY_PROTOCOL_VERSIONS =
      Set.of("2024-11-05", "2025-03-26", "2025-06-18", "2025-11-25");

  private final McpRouteResolver routeResolver;
  private final ToolAccessChecker accessChecker;
  private final UpstreamMcpClient upstreamClient;
  private final AuditLogger auditLogger;
  private final GatewayProperties properties;
  private final ExecutorService toolsListExecutor;
  private final boolean ownsExecutor;
  private final ObjectMapper mapper = new ObjectMapper();

  @Autowired
  public GatewayController(McpRouteResolver routeResolver, ToolAccessChecker accessChecker,
      UpstreamMcpClient upstreamClient, AuditLogger auditLogger, GatewayProperties properties) {
    this(routeResolver, accessChecker, upstreamClient, auditLogger, properties,
        Executors.newFixedThreadPool(8), true);
  }

  public GatewayController(McpRouteResolver routeResolver, ToolAccessChecker accessChecker,
      UpstreamMcpClient upstreamClient, AuditLogger auditLogger, GatewayProperties properties,
      ExecutorService toolsListExecutor) {
    this(routeResolver, accessChecker, upstreamClient, auditLogger, properties, toolsListExecutor, false);
  }

  private GatewayController(McpRouteResolver routeResolver, ToolAccessChecker accessChecker,
      UpstreamMcpClient upstreamClient, AuditLogger auditLogger, GatewayProperties properties,
      ExecutorService toolsListExecutor, boolean ownsExecutor) {
    this.routeResolver = routeResolver;
    this.accessChecker = accessChecker;
    this.upstreamClient = upstreamClient;
    this.auditLogger = auditLogger;
    this.properties = properties;
    this.toolsListExecutor = toolsListExecutor;
    this.ownsExecutor = ownsExecutor;
  }

  @PreDestroy
  public void shutdown() {
    if (ownsExecutor) {
      toolsListExecutor.shutdown();
    }
  }

  @GetMapping(value = "/mcp", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<byte[]> getMcp() {
    return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
        .header(HttpHeaders.ALLOW, "POST, DELETE")
        .contentType(MediaType.APPLICATION_JSON)
        .body(errorBody(null, -32601, "GET /mcp is not supported by this gateway"));
  }

  @DeleteMapping("/mcp")
  public ResponseEntity<byte[]> deleteMcp() {
    return ResponseEntity.accepted().build();
  }

  @PostMapping(value = "/mcp", consumes = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<byte[]> handle(
      @RequestHeader(value = "Mcp-Method", required = false) String methodHeader,
      @RequestHeader(value = "Mcp-Name", required = false) String nameHeader,
      @RequestHeader(value = "MCP-Protocol-Version", required = false) String protocolHeader,
      @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
      @RequestBody(required = false) byte[] body) {
    String requestId = UUID.randomUUID().toString();
    long started = System.currentTimeMillis();
    CallerIdentity caller = currentCaller();
    ParsedRequest parsed;
    try {
      parsed = parseRequest(methodHeader, nameHeader, protocolHeader, body);
    } catch (GatewayRequestException e) {
      return auditAndRespond(requestId, started, caller, e.method(), e.toolName(), "DENIED",
          errorResponse(e.status(), e.id(), e.code(), e.getMessage()), body, null, e.getMessage());
    }

    String method = parsed.method();
    if (parsed.notification()) {
      return auditAndRespond(requestId, started, caller, method, null, "ALLOWED",
          ResponseEntity.accepted().build(), body, null, null);
    }
    if ("server/discover".equals(method)) {
      return auditAndRespond(requestId, started, caller, method, null, "ALLOWED",
          jsonResponse(HttpStatus.OK, discoverResult(parsed)), body, null, null);
    }
    if ("initialize".equals(method)) {
      return auditAndRespond(requestId, started, caller, method, null, "ALLOWED",
          initializeResponse(parsed), body, null, null);
    }
    if ("ping".equals(method)) {
      if (GatewayProperties.MODERN_PROTOCOL_VERSION.equals(parsed.protocolVersion())) {
        return auditAndRespond(requestId, started, caller, method, null, "DENIED",
            errorResponse(HttpStatus.NOT_FOUND, parsed.id(), -32601, "Method not found: ping"),
            body, null, "Method not found: ping");
      }
      ObjectNode result = mapper.createObjectNode();
      return auditAndRespond(requestId, started, caller, method, null, "ALLOWED",
          jsonResponse(HttpStatus.OK, envelope(parsed.id(), result)), body, null, null);
    }
    if (McpRouteResolver.METHOD_TOOLS_LIST.equals(method)) {
      return handleToolsList(requestId, started, caller, authorization, body, parsed);
    }
    if (!McpRouteResolver.METHOD_TOOLS_CALL.equals(method)) {
      String message = "Method not found: " + method;
      return auditAndRespond(requestId, started, caller, method, parsed.toolName(), "DENIED",
          errorResponse(HttpStatus.NOT_FOUND, parsed.id(), -32601, message), body, null, message);
    }
    return handleToolsCall(requestId, started, caller, authorization, body, parsed);
  }

  private ResponseEntity<byte[]> handleToolsCall(String requestId, long started, CallerIdentity caller,
      String authorization, byte[] body, ParsedRequest parsed) {
    String toolName = parsed.toolName();
    RouteResolution resolution = routeResolver.resolveToolCall(toolName);
    if (!resolution.resolved()) {
      return auditAndRespond(requestId, started, caller, parsed.method(), toolName, "DENIED",
          errorResponse(HttpStatus.NOT_FOUND, parsed.id(), -32602, resolution.reason()), body, null,
          resolution.reason());
    }
    AccessDecision decision = accessChecker.check(caller, toolName);
    if (!decision.allowed()) {
      return auditAndRespond(requestId, started, caller, parsed.method(), toolName, "DENIED",
          errorResponse(HttpStatus.FORBIDDEN, parsed.id(), -32003, decision.reason()), body,
          resolution.upstream().getId(), decision.reason());
    }
    try {
      ResponseEntity<byte[]> upstream = upstreamClient.forward(resolution.upstream(),
          new UpstreamRequest(parsed.method(), toolName, parsed.upstreamBody(), authorization,
              parsed.protocolVersion()));
      String outcome = upstream.getStatusCode().is2xxSuccessful() && !hasJsonRpcError(upstream.getBody())
          ? "ALLOWED" : "FAILED";
      String error = "FAILED".equals(outcome)
          ? "Upstream " + resolution.upstream().getId() + " returned HTTP " + upstream.getStatusCode().value()
          : null;
      return auditAndRespond(requestId, started, caller, parsed.method(), toolName, outcome,
          upstream, body, resolution.upstream().getId(), error);
    } catch (Exception e) {
      String message = "Upstream " + resolution.upstream().getId() + " failed";
      return auditAndRespond(requestId, started, caller, parsed.method(), toolName, "FAILED",
          errorResponse(HttpStatus.BAD_GATEWAY, parsed.id(), -32603, message), body,
          resolution.upstream().getId(), message + ": " + e.getClass().getSimpleName());
    }
  }

  private ResponseEntity<byte[]> handleToolsList(String requestId, long started, CallerIdentity caller,
      String authorization, byte[] body, ParsedRequest parsed) {
    if (parsed.params().hasNonNull("cursor")) {
      String message = "Gateway tools/list does not accept a cursor; it returns the merged list";
      return auditAndRespond(requestId, started, caller, parsed.method(), null, "DENIED",
          errorResponse(HttpStatus.BAD_REQUEST, parsed.id(), -32602, message), body, null, message);
    }
    List<UpstreamServer> upstreams = routeResolver.resolveToolsList();
    List<CompletableFuture<ToolsListOutcome>> futures = upstreams.stream()
        .map(upstream -> CompletableFuture.supplyAsync(
            () -> listUpstreamTools(upstream, caller, authorization, parsed), toolsListExecutor))
        .toList();
    ArrayNode merged = mapper.createArrayNode();
    Set<String> seenTools = new LinkedHashSet<>();
    int failures = 0;
    List<String> failureSummaries = new ArrayList<>();
    for (int i = 0; i < futures.size(); i++) {
      UpstreamServer upstream = upstreams.get(i);
      ToolsListOutcome outcome;
      try {
        outcome = futures.get(i).join();
      } catch (RuntimeException e) {
        outcome = ToolsListOutcome.failed(upstream, "Upstream " + upstream.getId() + " did not answer tools/list");
      }
      if (outcome.error() != null) {
        failures++;
        failureSummaries.add(outcome.error());
        if (merged.size() < properties.getUpstream().getMaxTools()) {
          merged.add(errorToolEntry(upstream, outcome.error()));
        }
        continue;
      }
      for (JsonNode tool : outcome.tools()) {
        String name = tool.path("name").asText(null);
        if (name != null && seenTools.add(name) && merged.size() < properties.getUpstream().getMaxTools()) {
          merged.add(tool.deepCopy());
        }
      }
    }
    ObjectNode result = mapper.createObjectNode();
    result.set("tools", merged);
    if (GatewayProperties.MODERN_PROTOCOL_VERSION.equals(parsed.protocolVersion())) {
      result.put("resultType", "complete");
      result.put("cacheScope", "private");
      result.put("ttlMs", 0);
      result.set("_meta", serverInfoMeta());
    }
    String decision = failures == 0 ? "ALLOWED" : (failures == upstreams.size() && !upstreams.isEmpty() ? "FAILED" : "PARTIAL");
    String error = failureSummaries.isEmpty() ? null : String.join("; ", failureSummaries);
    return auditAndRespond(requestId, started, caller, parsed.method(), null, decision,
        jsonResponse(HttpStatus.OK, envelope(parsed.id(), result)), body, null, error);
  }

  private ToolsListOutcome listUpstreamTools(UpstreamServer upstream, CallerIdentity caller,
      String authorization, ParsedRequest parsed) {
    List<JsonNode> tools = new ArrayList<>();
    String cursor = null;
    int maxPages = properties.getUpstream().getMaxToolsListPages();
    for (int page = 0; page < maxPages; page++) {
      byte[] pageBody = toolsListPageBody(parsed, cursor);
      ResponseEntity<byte[]> response;
      try {
        response = upstreamClient.forward(upstream,
            new UpstreamRequest(McpRouteResolver.METHOD_TOOLS_LIST, null, pageBody, authorization,
                parsed.protocolVersion()));
      } catch (Exception e) {
        return ToolsListOutcome.failed(upstream,
            "Upstream " + upstream.getId() + " did not answer tools/list (" + e.getClass().getSimpleName() + ")");
      }
      if (!response.getStatusCode().is2xxSuccessful()) {
        return ToolsListOutcome.failed(upstream,
            "Upstream " + upstream.getId() + " answered tools/list with HTTP " + response.getStatusCode().value());
      }
      JsonNode message;
      try {
        message = response.getBody() == null ? null : mapper.readTree(response.getBody());
      } catch (Exception e) {
        return ToolsListOutcome.failed(upstream,
            "Upstream " + upstream.getId() + " returned malformed tools/list JSON");
      }
      JsonNode result = message == null ? null : message.get("result");
      JsonNode pageTools = result == null ? null : result.get("tools");
      if (pageTools == null || !pageTools.isArray()) {
        return ToolsListOutcome.failed(upstream,
            "Upstream " + upstream.getId() + " returned tools/list without a tools array");
      }
      for (JsonNode tool : pageTools) {
        String name = tool.isObject() ? tool.path("name").asText(null) : null;
        if (name == null || name.isBlank() || !ownsTool(upstream, name)) {
          continue;
        }
        if (properties.getSecurity().isFilterToolsListByAccess()
            && !accessChecker.check(caller, name).allowed()) {
          continue;
        }
        tools.add(tool.deepCopy());
        if (tools.size() >= properties.getUpstream().getMaxTools()) {
          return ToolsListOutcome.succeeded(tools);
        }
      }
      JsonNode nextCursor = result.get("nextCursor");
      if (nextCursor == null || nextCursor.isNull()) {
        return ToolsListOutcome.succeeded(tools);
      }
      if (!nextCursor.isTextual() || nextCursor.asText().isBlank() || nextCursor.asText().equals(cursor)) {
        return ToolsListOutcome.failed(upstream,
            "Upstream " + upstream.getId() + " returned an invalid tools/list cursor");
      }
      cursor = nextCursor.asText();
    }
    return ToolsListOutcome.failed(upstream,
        "Upstream " + upstream.getId() + " exceeded the tools/list page limit");
  }

  private boolean ownsTool(UpstreamServer upstream, String toolName) {
    List<String> patterns = upstream.getTools() == null ? List.of() : upstream.getTools();
    return patterns.stream().anyMatch(pattern -> McpRouteResolver.matches(pattern, toolName));
  }

  private byte[] toolsListPageBody(ParsedRequest parsed, String cursor) {
    ObjectNode root = parsed.root().deepCopy();
    ObjectNode params = root.has("params") && root.get("params").isObject()
        ? (ObjectNode) root.get("params")
        : root.putObject("params");
    if (cursor == null) {
      params.remove("cursor");
    } else {
      params.put("cursor", cursor);
    }
    return write(root);
  }

  private ParsedRequest parseRequest(String methodHeader, String nameHeader, String protocolHeader, byte[] body) {
    String headerMethod = blankToNull(methodHeader);
    String headerTool = McpHeaderCodec.decode(blankToNull(nameHeader));
    if (nameHeader != null && !nameHeader.isBlank() && headerTool == null) {
      throw new GatewayRequestException(HttpStatus.BAD_REQUEST, null, -32020,
          "Mcp-Name header is malformed", headerMethod, null);
    }
    if (body == null || body.length == 0) {
      if (headerMethod == null) {
        throw new GatewayRequestException(HttpStatus.BAD_REQUEST, null, -32600,
            "Mcp-Method header or JSON-RPC body is required", null, headerTool);
      }
      ObjectNode root = mapper.createObjectNode();
      root.put("jsonrpc", "2.0");
      root.put("id", 1);
      root.put("method", headerMethod);
      ObjectNode params = root.putObject("params");
      if (McpRouteResolver.METHOD_TOOLS_CALL.equals(headerMethod)) {
        if (headerTool == null) {
          throw new GatewayRequestException(HttpStatus.BAD_REQUEST, root.get("id"), -32602,
              "Mcp-Name header is required for tools/call", headerMethod, null);
        }
        params.put("name", headerTool);
        params.putObject("arguments");
      }
      return parsed(root, headerMethod, headerTool, protocolHeader, false);
    }

    JsonNode parsedBody;
    try {
      parsedBody = mapper.readTree(body);
    } catch (java.io.IOException e) {
      throw new GatewayRequestException(HttpStatus.BAD_REQUEST, null, -32700,
          "Request body is not valid JSON", headerMethod, headerTool);
    }
    if (parsedBody == null || !parsedBody.isObject()) {
      throw new GatewayRequestException(HttpStatus.BAD_REQUEST, null, -32600,
          "JSON-RPC request must be an object", headerMethod, headerTool);
    }
    ObjectNode root = (ObjectNode) parsedBody.deepCopy();
    JsonNode id = root.get("id");
    if (id != null && !id.isTextual() && !id.isIntegralNumber()) {
      throw new GatewayRequestException(HttpStatus.BAD_REQUEST, null, -32600,
          "JSON-RPC id must be a string or integer", headerMethod, headerTool);
    }
    if (root.has("jsonrpc") && !"2.0".equals(root.path("jsonrpc").asText(null))) {
      throw new GatewayRequestException(HttpStatus.BAD_REQUEST, id, -32600,
          "JSON-RPC version must be 2.0", headerMethod, headerTool);
    }
    String bodyMethod = root.path("method").asText(null);
    if (bodyMethod == null || bodyMethod.isBlank()) {
      bodyMethod = headerMethod;
      if (bodyMethod == null) {
        throw new GatewayRequestException(HttpStatus.BAD_REQUEST, id, -32600,
            "JSON-RPC method is required", null, headerTool);
      }
      root.put("method", bodyMethod);
    }
    if (headerMethod != null && !headerMethod.equals(bodyMethod)) {
      throw new GatewayRequestException(HttpStatus.BAD_REQUEST, id, -32020,
          "Mcp-Method header does not match the JSON-RPC method", headerMethod, headerTool);
    }
    if (root.has("params") && !root.get("params").isObject()) {
      throw new GatewayRequestException(HttpStatus.BAD_REQUEST, id, -32602,
          "JSON-RPC params must be an object", bodyMethod, headerTool);
    }
    ObjectNode params = root.has("params") ? (ObjectNode) root.get("params") : root.putObject("params");
    String bodyTool = params.path("name").asText(null);
    if (McpRouteResolver.METHOD_TOOLS_CALL.equals(bodyMethod)) {
      if (bodyTool == null || bodyTool.isBlank()) {
        bodyTool = headerTool;
        if (bodyTool == null) {
          throw new GatewayRequestException(HttpStatus.BAD_REQUEST, id, -32602,
              "Tool name is required in Mcp-Name or params.name", bodyMethod, null);
        }
        params.put("name", bodyTool);
      }
      if (headerTool != null && !headerTool.equals(bodyTool)) {
        throw new GatewayRequestException(HttpStatus.BAD_REQUEST, id, -32020,
            "Mcp-Name header does not match params.name", bodyMethod, headerTool);
      }
      if (params.has("arguments") && !params.get("arguments").isObject()) {
        throw new GatewayRequestException(HttpStatus.BAD_REQUEST, id, -32602,
            "Tool arguments must be an object", bodyMethod, bodyTool);
      }
      if (!params.has("arguments")) {
        params.putObject("arguments");
      }
    }
    boolean notification = id == null && bodyMethod.startsWith("notifications/");
    if (id == null && !notification) {
      root.put("id", 1);
      id = root.get("id");
    }
    root.put("jsonrpc", "2.0");
    return parsed(root, bodyMethod, bodyTool, protocolHeader, notification);
  }

  private ParsedRequest parsed(ObjectNode root, String method, String toolName, String protocolHeader,
      boolean notification) {
    ObjectNode params = root.has("params") && root.get("params").isObject()
        ? (ObjectNode) root.get("params")
        : root.putObject("params");
    String envelopeVersion = params.path("_meta").path("io.modelcontextprotocol/protocolVersion").asText(null);
    String headerVersion = blankToNull(protocolHeader);
    if (headerVersion != null && envelopeVersion != null && !headerVersion.equals(envelopeVersion)) {
      throw new GatewayRequestException(HttpStatus.BAD_REQUEST, root.get("id"), -32020,
          "MCP-Protocol-Version header does not match the request envelope", method, toolName);
    }
    String protocolVersion = headerVersion != null ? headerVersion : envelopeVersion;
    if (protocolVersion == null) {
      protocolVersion = "initialize".equals(method)
          ? params.path("protocolVersion").asText("2025-03-26")
          : properties.getProtocolVersion();
    }
    if (!GatewayProperties.MODERN_PROTOCOL_VERSION.equals(protocolVersion)
        && !LEGACY_PROTOCOL_VERSIONS.contains(protocolVersion)) {
      throw new GatewayRequestException(HttpStatus.BAD_REQUEST, root.get("id"), -32022,
          "Unsupported protocol version: " + protocolVersion, method, toolName);
    }
    return new ParsedRequest(root, root.get("id"), method, toolName, params, protocolVersion,
        notification, write(root));
  }

  private ObjectNode discoverResult(ParsedRequest parsed) {
    ObjectNode result = mapper.createObjectNode();
    result.putArray("supportedVersions").add(GatewayProperties.MODERN_PROTOCOL_VERSION);
    ObjectNode capabilities = result.putObject("capabilities");
    capabilities.putObject("tools").put("listChanged", false);
    result.put("resultType", "complete");
    result.put("cacheScope", "private");
    result.put("ttlMs", 0);
    result.set("_meta", serverInfoMeta());
    return envelope(parsed.id(), result);
  }

  private ResponseEntity<byte[]> initializeResponse(ParsedRequest parsed) {
    String requested = parsed.params().path("protocolVersion").asText(null);
    String negotiated = LEGACY_PROTOCOL_VERSIONS.contains(requested) ? requested : "2025-03-26";
    ObjectNode result = mapper.createObjectNode();
    result.put("protocolVersion", negotiated);
    ObjectNode capabilities = result.putObject("capabilities");
    capabilities.putObject("tools").put("listChanged", false);
    ObjectNode serverInfo = result.putObject("serverInfo");
    serverInfo.put("name", properties.getServerCard().getName());
    serverInfo.put("version", properties.getServerCard().getVersion());
    result.put("instructions", properties.getServerCard().getDescription());
    return ResponseEntity.ok()
        .contentType(MediaType.APPLICATION_JSON)
        .header("Mcp-Session-Id", UUID.randomUUID().toString())
        .body(write(envelope(parsed.id(), result)));
  }

  private ObjectNode serverInfoMeta() {
    ObjectNode meta = mapper.createObjectNode();
    ObjectNode serverInfo = meta.putObject("io.modelcontextprotocol/serverInfo");
    serverInfo.put("name", properties.getServerCard().getName());
    serverInfo.put("version", properties.getServerCard().getVersion());
    return meta;
  }

  private ObjectNode envelope(JsonNode id, ObjectNode result) {
    ObjectNode envelope = mapper.createObjectNode();
    envelope.put("jsonrpc", "2.0");
    if (id == null) {
      envelope.putNull("id");
    } else {
      envelope.set("id", id.deepCopy());
    }
    envelope.set("result", result);
    return envelope;
  }

  private ObjectNode errorToolEntry(UpstreamServer upstream, String error) {
    ObjectNode entry = mapper.createObjectNode();
    entry.put("name", "gateway-error:" + upstream.getId());
    entry.put("description", error);
    ObjectNode schema = entry.putObject("inputSchema");
    schema.put("type", "object");
    schema.putObject("properties");
    ObjectNode meta = entry.putObject("_meta");
    meta.put("gatewayError", true);
    meta.put("upstreamId", upstream.getId());
    return entry;
  }

  private boolean hasJsonRpcError(byte[] body) {
    if (body == null || body.length == 0) {
      return false;
    }
    try {
      JsonNode parsed = mapper.readTree(body);
      return parsed != null && parsed.has("error");
    } catch (Exception e) {
      return true;
    }
  }

  private ResponseEntity<byte[]> jsonResponse(HttpStatus status, ObjectNode body) {
    return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(write(body));
  }

  private ResponseEntity<byte[]> errorResponse(HttpStatus status, JsonNode id, int code, String message) {
    return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON)
        .body(errorBody(id, code, message));
  }

  private byte[] errorBody(JsonNode id, int code, String message) {
    ObjectNode envelope = mapper.createObjectNode();
    envelope.put("jsonrpc", "2.0");
    if (id == null) {
      envelope.putNull("id");
    } else {
      envelope.set("id", id.deepCopy());
    }
    ObjectNode error = envelope.putObject("error");
    error.put("code", code);
    error.put("message", message);
    return write(envelope);
  }

  private ResponseEntity<byte[]> auditAndRespond(String requestId, long started, CallerIdentity caller,
      String method, String toolName, String decision, ResponseEntity<byte[]> response, byte[] body,
      String upstreamId, String error) {
    if (properties.getAudit().isEnabled()) {
      String hash = properties.getAudit().isLogArgumentsHash() ? AuditLogger.hashArguments(body) : null;
      auditLogger.log(new AuditRecord(Instant.now(), requestId, caller.subject(), method, toolName,
          upstreamId, decision, response.getStatusCode().value(), System.currentTimeMillis() - started,
          hash, error));
    }
    return response;
  }

  private CallerIdentity currentCaller() {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication instanceof JwtAuthenticationToken jwtToken) {
      Set<String> roles = new LinkedHashSet<>();
      Set<String> scopes = new LinkedHashSet<>();
      Set<GrantedAuthority> authorities = new LinkedHashSet<>(authentication.getAuthorities());
      Jwt jwt = jwtToken.getToken();
      if (jwt != null) {
        authorities.addAll(GatewayJwtAuthenticationConverter.extractAuthorities(jwt));
      }
      authorities.forEach(authority -> {
        String value = authority.getAuthority();
        if (value.startsWith("ROLE_")) {
          roles.add(value.substring("ROLE_".length()));
        } else if (value.startsWith("SCOPE_")) {
          scopes.add(value.substring("SCOPE_".length()));
        }
      });
      return new CallerIdentity(jwtToken.getName(), List.copyOf(roles), List.copyOf(scopes));
    }
    if (authentication != null && authentication.isAuthenticated()
        && !"anonymousUser".equals(authentication.getName())) {
      Set<String> roles = new LinkedHashSet<>();
      Set<String> scopes = new LinkedHashSet<>();
      authentication.getAuthorities().forEach(authority -> {
        String value = authority.getAuthority();
        if (value.startsWith("ROLE_")) {
          roles.add(value.substring("ROLE_".length()));
        } else if (value.startsWith("SCOPE_")) {
          scopes.add(value.substring("SCOPE_".length()));
        }
      });
      return new CallerIdentity(authentication.getName(), List.copyOf(roles), List.copyOf(scopes));
    }
    return CallerIdentity.anonymous();
  }

  @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
  public ResponseEntity<byte[]> unsupportedMediaType(HttpMediaTypeNotSupportedException e) {
    return errorResponse(HttpStatus.UNSUPPORTED_MEDIA_TYPE, null, -32600,
        "Content-Type must be application/json");
  }

  @ExceptionHandler(HttpMessageNotReadableException.class)
  public ResponseEntity<byte[]> unreadableBody(HttpMessageNotReadableException e) {
    Throwable cause = e;
    while (cause != null) {
      if (cause instanceof GatewayRequestSizeFilter.RequestTooLargeException) {
        return errorResponse(HttpStatus.PAYLOAD_TOO_LARGE, null, -32600, cause.getMessage());
      }
      cause = cause.getCause();
    }
    return errorResponse(HttpStatus.BAD_REQUEST, null, -32700, "Request body could not be read");
  }

  private String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }

  private byte[] write(JsonNode node) {
    try {
      return mapper.writeValueAsBytes(node);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Failed to serialize MCP message", e);
    }
  }

  private record ParsedRequest(ObjectNode root, JsonNode id, String method, String toolName,
      ObjectNode params, String protocolVersion, boolean notification, byte[] upstreamBody) {
  }

  private record ToolsListOutcome(List<JsonNode> tools, String error) {
    static ToolsListOutcome succeeded(List<JsonNode> tools) {
      return new ToolsListOutcome(tools, null);
    }

    static ToolsListOutcome failed(UpstreamServer upstream, String error) {
      return new ToolsListOutcome(List.of(), error);
    }
  }

  private static class GatewayRequestException extends RuntimeException {
    private final HttpStatus status;
    private final JsonNode id;
    private final int code;
    private final String method;
    private final String toolName;

    GatewayRequestException(HttpStatus status, JsonNode id, int code, String message,
        String method, String toolName) {
      super(message);
      this.status = status;
      this.id = id;
      this.code = code;
      this.method = method;
      this.toolName = toolName;
    }

    HttpStatus status() { return status; }
    JsonNode id() { return id; }
    int code() { return code; }
    String method() { return method; }
    String toolName() { return toolName; }
  }
}
