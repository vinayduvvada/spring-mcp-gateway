package io.github.vinayduvvada.mcpgateway.federation;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;

import io.github.vinayduvvada.mcpgateway.audit.AuditLogger;
import io.github.vinayduvvada.mcpgateway.config.GatewayProperties;
import io.github.vinayduvvada.mcpgateway.config.GatewayProperties.UpstreamServer;
import io.github.vinayduvvada.mcpgateway.routing.McpRouteResolver;
import io.github.vinayduvvada.mcpgateway.routing.RouteResolution;
import io.github.vinayduvvada.mcpgateway.security.AccessDecision;
import io.github.vinayduvvada.mcpgateway.security.CallerIdentity;

@WebMvcTest(GatewayController.class)
@Import(GatewayController.class)
@AutoConfigureMockMvc(addFilters = false)
class GatewayControllerTest {

  @Autowired
  private MockMvc mockMvc;

  @MockBean
  private McpRouteResolver routeResolver;

  @MockBean
  private io.github.vinayduvvada.mcpgateway.security.ToolAccessChecker accessChecker;

  @MockBean
  private UpstreamMcpClient upstreamClient;

  @MockBean
  private AuditLogger auditLogger;

  @MockBean
  private GatewayProperties properties;

  private void auditEnabled() {
    GatewayProperties.Audit audit = new GatewayProperties.Audit();
    audit.setEnabled(true);
    when(properties.getAudit()).thenReturn(audit);
    when(properties.getUpstream()).thenReturn(new GatewayProperties.Upstream());
    when(properties.getSecurity()).thenReturn(new GatewayProperties.Security());
    when(properties.getServerCard()).thenReturn(new GatewayProperties.ServerCard());
    when(properties.getProtocolVersion()).thenReturn(GatewayProperties.MODERN_PROTOCOL_VERSION);
    when(accessChecker.check(any(CallerIdentity.class), anyString())).thenReturn(AccessDecision.allowed("ok"));
  }

  private static UpstreamServer upstream(String id) {
    UpstreamServer server = new UpstreamServer();
    server.setId(id);
    server.setBaseUrl("http://localhost:9000/" + id + "/mcp");
    server.setTools(List.of("*"));
    return server;
  }

  @Test
  void missingMethodHeaderIsBadRequest() throws Exception {
    auditEnabled();

    mockMvc.perform(post("/mcp")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.message").value("JSON-RPC method is required"));
  }

  @Test
  void unsupportedMethodIsBadRequest() throws Exception {
    auditEnabled();

    mockMvc.perform(post("/mcp")
            .contentType(MediaType.APPLICATION_JSON)
            .header("Mcp-Method", "resources/list")
            .content("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"resources/list\",\"params\":{}}"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error.code").value(-32601));
  }

  @Test
  void unknownToolIsNotFound() throws Exception {
    auditEnabled();
    when(routeResolver.resolveToolCall("nope")).thenReturn(RouteResolution.unresolved("No upstream owns tool: nope"));

    mockMvc.perform(post("/mcp")
            .contentType(MediaType.APPLICATION_JSON)
            .header("Mcp-Method", "tools/call")
            .header("Mcp-Name", "nope")
            .content("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\"nope\",\"arguments\":{}}}"))
        .andExpect(status().isNotFound());
  }

  @Test
  void deniedToolIsForbidden() throws Exception {
    auditEnabled();
    when(routeResolver.resolveToolCall("admin_purge"))
        .thenReturn(RouteResolution.resolved(upstream("admin")));
    when(accessChecker.check(any(CallerIdentity.class), eq("admin_purge")))
        .thenReturn(AccessDecision.denied("Caller lacks a required role"));

    mockMvc.perform(post("/mcp")
            .contentType(MediaType.APPLICATION_JSON)
            .header("Mcp-Method", "tools/call")
            .header("Mcp-Name", "admin_purge")
            .content("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\"admin_purge\",\"arguments\":{}}}"))
        .andExpect(status().isForbidden());
  }

  @Test
  void allowedToolForwardsToUpstream() throws Exception {
    auditEnabled();
    UpstreamServer weather = upstream("weather");
    when(routeResolver.resolveToolCall("get_forecast")).thenReturn(RouteResolution.resolved(weather));
    when(accessChecker.check(any(CallerIdentity.class), eq("get_forecast")))
        .thenReturn(AccessDecision.allowed("ok"));
    when(upstreamClient.forward(eq(weather), any(UpstreamRequest.class)))
        .thenReturn(ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
            .body("{\"result\":{\"temp\":21}}".getBytes()));

    mockMvc.perform(post("/mcp")
            .contentType(MediaType.APPLICATION_JSON)
            .header("Mcp-Method", "tools/call")
            .header("Mcp-Name", "get_forecast")
            .content("{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":\"tools/call\",\"params\":{\"name\":\"get_forecast\",\"arguments\":{}}}"))
        .andExpect(status().isOk())
        .andExpect(content().json("{\"result\":{\"temp\":21}}"));
  }

  @Test
  void toolsListMergesUpstreamTools() throws Exception {
    auditEnabled();
    UpstreamServer weather = upstream("weather");
    UpstreamServer search = upstream("search");
    when(routeResolver.resolveToolsList()).thenReturn(List.of(weather, search));
    when(upstreamClient.forward(eq(weather), any(UpstreamRequest.class)))
        .thenReturn(ResponseEntity.ok().body(
            "{\"result\":{\"tools\":[{\"name\":\"get_forecast\"}]}}".getBytes()));
    when(upstreamClient.forward(eq(search), any(UpstreamRequest.class)))
        .thenReturn(ResponseEntity.ok().body(
            "{\"result\":{\"tools\":[{\"name\":\"search_repos\"}]}}".getBytes()));

    mockMvc.perform(post("/mcp")
            .contentType(MediaType.APPLICATION_JSON)
            .header("Mcp-Method", "tools/list")
            .content("{\"jsonrpc\":\"2.0\",\"id\":11,\"method\":\"tools/list\",\"params\":{}}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(11))
        .andExpect(jsonPath("$.result.resultType").value("complete"))
        .andExpect(jsonPath("$.result.tools[0].name").value("get_forecast"))
        .andExpect(jsonPath("$.result.tools[1].name").value("search_repos"));
  }

  @Test
  void headerBodyToolMismatchIsRejectedBeforeRouting() throws Exception {
    auditEnabled();

    mockMvc.perform(post("/mcp")
            .contentType(MediaType.APPLICATION_JSON)
            .header("Mcp-Method", "tools/call")
            .header("Mcp-Name", "get_forecast")
            .content("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\"admin_purge\",\"arguments\":{}}}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value(-32020));
  }

  @Test
  void malformedJsonIsParseError() throws Exception {
    auditEnabled();

    mockMvc.perform(post("/mcp")
            .contentType(MediaType.APPLICATION_JSON)
            .header("Mcp-Method", "tools/list")
            .content("{not-json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value(-32700));
  }

  @Test
  void modernDiscoverReturnsGatewayCapabilities() throws Exception {
    auditEnabled();

    mockMvc.perform(post("/mcp")
            .contentType(MediaType.APPLICATION_JSON)
            .header("MCP-Protocol-Version", "2026-07-28")
            .header("Mcp-Method", "server/discover")
            .content("{\"jsonrpc\":\"2.0\",\"id\":9,\"method\":\"server/discover\",\"params\":{\"_meta\":{\"io.modelcontextprotocol/protocolVersion\":\"2026-07-28\",\"io.modelcontextprotocol/clientCapabilities\":{}}}}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.result.supportedVersions[0]").value("2026-07-28"))
        .andExpect(jsonPath("$.result.capabilities.tools.listChanged").value(false));
  }

  @Test
  void legacyInitializeReturnsSessionHeader() throws Exception {
    auditEnabled();

    mockMvc.perform(post("/mcp")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"2025-03-26\",\"capabilities\":{},\"clientInfo\":{\"name\":\"test\",\"version\":\"1\"}} }"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.result.protocolVersion").value("2025-03-26"))
        .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().exists("Mcp-Session-Id"));
  }
}
