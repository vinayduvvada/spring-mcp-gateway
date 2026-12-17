package io.github.vinayduvvada.mcpgateway.catalog;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import io.github.vinayduvvada.mcpgateway.config.GatewayProperties;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Serves OAuth protected resource metadata so MCP clients can discover the issuer
 * from the gateway 401 challenge.
 */
@RestController
@ConditionalOnProperty(prefix = "mcp.gateway.security", name = "enabled", havingValue = "true")
public class OAuthProtectedResourceController {

  private final GatewayProperties properties;
  private final Environment environment;

  public OAuthProtectedResourceController(GatewayProperties properties, Environment environment) {
    this.properties = properties;
    this.environment = environment;
  }

  @GetMapping(value = "/.well-known/oauth-protected-resource", produces = MediaType.APPLICATION_JSON_VALUE)
  public Map<String, Object> metadata(HttpServletRequest request) {
    Map<String, Object> metadata = new LinkedHashMap<>();
    metadata.put("resource", CatalogController.mcpEndpoint(properties, request));
    String issuer = environment.getProperty("spring.security.oauth2.resourceserver.jwt.issuer-uri");
    if (issuer != null && !issuer.isBlank()) {
      metadata.put("authorization_servers", List.of(issuer));
    }
    metadata.put("bearer_methods_supported", List.of("header"));
    LinkedHashSet<String> scopes = new LinkedHashSet<>();
    properties.getRbac().forEach(rule -> scopes.addAll(rule.getScopes()));
    if (!scopes.isEmpty()) {
      metadata.put("scopes_supported", new ArrayList<>(scopes));
    }
    metadata.put("resource_name", properties.getServerCard().getName());
    return metadata;
  }
}
