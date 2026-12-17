package io.github.vinayduvvada.mcpgateway.catalog;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import io.github.vinayduvvada.mcpgateway.config.GatewayProperties;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Serves the gateway Server Card and the AI Catalog document.
 */
@RestController
public class CatalogController {

  private final ServerCardService serverCardService;
  private final GatewayProperties properties;

  public CatalogController(ServerCardService serverCardService) {
    this(serverCardService, new GatewayProperties());
  }

  @Autowired
  public CatalogController(ServerCardService serverCardService, GatewayProperties properties) {
    this.serverCardService = serverCardService;
    this.properties = properties;
  }

  @GetMapping(value = "/.well-known/ai-catalog.json", produces = MediaType.APPLICATION_JSON_VALUE)
  public ServerCardService.AiCatalog catalog(HttpServletRequest request) {
    return serverCardService.buildCatalog(mcpEndpoint(properties, request));
  }

  @GetMapping(value = "/server-card.json", produces = MediaType.APPLICATION_JSON_VALUE)
  public ServerCard serverCard(HttpServletRequest request) {
    return serverCardService.buildCard(mcpEndpoint(properties, request));
  }

  static String mcpEndpoint(GatewayProperties properties, HttpServletRequest request) {
    String publicBaseUrl = properties.getServerCard().getPublicBaseUrl();
    if (publicBaseUrl != null && !publicBaseUrl.isBlank()) {
      String base = publicBaseUrl.endsWith("/") ? publicBaseUrl.substring(0, publicBaseUrl.length() - 1) : publicBaseUrl;
      return base.endsWith("/mcp") ? base : base + "/mcp";
    }
    StringBuilder base = new StringBuilder();
    base.append(request.getScheme()).append("://").append(request.getServerName());
    int port = request.getServerPort();
    boolean defaultPort = ("http".equals(request.getScheme()) && port == 80)
        || ("https".equals(request.getScheme()) && port == 443);
    if (port > 0 && !defaultPort) {
      base.append(':').append(port);
    }
    if (request.getContextPath() != null) {
      base.append(request.getContextPath());
    }
    return base.append("/mcp").toString();
  }
}
