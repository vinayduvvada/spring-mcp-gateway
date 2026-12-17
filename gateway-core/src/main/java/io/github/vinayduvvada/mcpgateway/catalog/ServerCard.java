package io.github.vinayduvvada.mcpgateway.catalog;

import java.util.List;

/**
 * Server Card for this gateway, following the MCP Server Cards extension: a cacheable
 * static document describing the gateway and the tools it fronts.
 */
public record ServerCard(
    String name,
    String version,
    String description,
    String mcpEndpoint,
    List<String> authTypes,
    List<CardTool> tools) {

  /**
   * One tool advertised on the card. The description comes from the upstream declaration
   * when known; the gateway itself does not invent tool descriptions.
   */
  public record CardTool(String name, String upstreamId, String description) {
  }
}
