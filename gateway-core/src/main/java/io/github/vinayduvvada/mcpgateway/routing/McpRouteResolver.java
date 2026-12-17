package io.github.vinayduvvada.mcpgateway.routing;

import java.util.List;

import io.github.vinayduvvada.mcpgateway.config.GatewayProperties;
import io.github.vinayduvvada.mcpgateway.config.GatewayProperties.UpstreamServer;

/**
 * Routes an incoming MCP request to an upstream server using only the
 * {@code Mcp-Method} and {@code Mcp-Name} headers. The request body is never parsed for routing.
 */
public class McpRouteResolver {

  public static final String METHOD_TOOLS_CALL = "tools/call";
  public static final String METHOD_TOOLS_LIST = "tools/list";

  private final List<UpstreamServer> upstreams;

  public McpRouteResolver(GatewayProperties properties) {
    this(properties.getUpstreams());
  }

  public McpRouteResolver(List<UpstreamServer> upstreams) {
    this.upstreams = upstreams == null ? List.of() : List.copyOf(upstreams);
    for (UpstreamServer upstream : this.upstreams) {
      List<String> tools = upstream.getTools() == null ? List.of() : upstream.getTools();
      for (String pattern : tools) {
        GatewayProperties.validateToolPattern(pattern, "upstream tool pattern");
      }
    }
  }

  /**
   * Resolve a {@code tools/call} request to the upstream that owns the named tool.
   */
  public RouteResolution resolveToolCall(String toolName) {
    if (toolName == null || toolName.isBlank()) {
      return RouteResolution.unresolved("Mcp-Name header is required for tools/call");
    }
    for (UpstreamServer upstream : upstreams) {
      List<String> tools = upstream.getTools() == null ? List.of() : upstream.getTools();
      for (String pattern : tools) {
        if (matches(pattern, toolName)) {
          return RouteResolution.resolved(upstream);
        }
      }
    }
    return RouteResolution.unresolved("No upstream owns tool: " + toolName);
  }

  /**
   * A {@code tools/list} request fans out to every configured upstream.
   */
  public List<UpstreamServer> resolveToolsList() {
    return upstreams;
  }

  /**
   * Match a tool name against a pattern: an exact name, or a prefix ending in {@code *}.
   */
  public static boolean matches(String pattern, String toolName) {
    if (pattern == null || toolName == null) {
      return false;
    }
    if (pattern.endsWith("*")) {
      return toolName.startsWith(pattern.substring(0, pattern.length() - 1));
    }
    return pattern.equals(toolName);
  }
}
