package io.github.vinayduvvada.mcpgateway.catalog;

import java.util.ArrayList;
import java.util.List;

import io.github.vinayduvvada.mcpgateway.config.GatewayProperties;
import io.github.vinayduvvada.mcpgateway.config.GatewayProperties.UpstreamServer;

/**
 * Builds the gateway Server Card from configuration. Concrete tool names come from the
 * upstream declarations; wildcard patterns are listed as declared so the card never
 * claims a tool the gateway cannot route.
 */
public class ServerCardService {

  private final GatewayProperties properties;

  public ServerCardService(GatewayProperties properties) {
    this.properties = properties;
  }

  public ServerCard buildCard(String mcpEndpoint) {
    List<ServerCard.CardTool> tools = new ArrayList<>();
    java.util.Set<String> seen = new java.util.HashSet<>();
    for (UpstreamServer upstream : properties.getUpstreams()) {
      List<String> declared = upstream.getTools() == null ? List.of() : upstream.getTools();
      for (String tool : declared) {
        if (seen.add(upstream.getId() + "\n" + tool)) {
          String description = tool.endsWith("*")
              ? "Tools matching " + tool + " hosted by upstream " + upstream.getId()
              : "Tool hosted by upstream " + upstream.getId();
          tools.add(new ServerCard.CardTool(tool, upstream.getId(), description));
        }
      }
    }
    List<String> authTypes = properties.getSecurity().isEnabled()
        ? List.of("oauth2")
        : List.of("none");
    GatewayProperties.ServerCard card = properties.getServerCard();
    return new ServerCard(card.getName(), card.getVersion(), card.getDescription(), mcpEndpoint, authTypes, tools);
  }

  /**
   * The AI Catalog document served at {@code /.well-known/ai-catalog.json}: a list with one
   * entry per server the gateway fronts, starting with the gateway itself.
   */
  public AiCatalog buildCatalog(String mcpEndpoint) {
    return new AiCatalog(List.of(buildCard(mcpEndpoint)));
  }

  public record AiCatalog(List<ServerCard> servers) {
  }
}
