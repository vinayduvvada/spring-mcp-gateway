package io.github.vinayduvvada.mcpgateway.routing;

import io.github.vinayduvvada.mcpgateway.config.GatewayProperties.UpstreamServer;

/**
 * Outcome of resolving an incoming MCP request to an upstream server.
 */
public record RouteResolution(boolean resolved, UpstreamServer upstream, String reason) {

  public static RouteResolution resolved(UpstreamServer upstream) {
    return new RouteResolution(true, upstream, null);
  }

  public static RouteResolution unresolved(String reason) {
    return new RouteResolution(false, null, reason);
  }
}
