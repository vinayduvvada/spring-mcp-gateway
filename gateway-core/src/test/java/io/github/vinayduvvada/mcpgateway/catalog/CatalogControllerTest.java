package io.github.vinayduvvada.mcpgateway.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import io.github.vinayduvvada.mcpgateway.config.GatewayProperties;

class CatalogControllerTest {

  @Test
  void configuredPublicBaseUrlWinsOverRequestHost() {
    GatewayProperties properties = new GatewayProperties();
    properties.getServerCard().setPublicBaseUrl("https://gateway.example.com/api");
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/server-card.json");
    request.setScheme("http");
    request.setServerName("attacker.example");
    request.setServerPort(8080);

    assertThat(CatalogController.mcpEndpoint(properties, request))
        .isEqualTo("https://gateway.example.com/api/mcp");
  }

  @Test
  void requestEndpointIncludesContextPath() {
    GatewayProperties properties = new GatewayProperties();
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/app/server-card.json");
    request.setScheme("https");
    request.setServerName("gateway.example.com");
    request.setServerPort(443);
    request.setContextPath("/app");

    assertThat(CatalogController.mcpEndpoint(properties, request))
        .isEqualTo("https://gateway.example.com/app/mcp");
  }
}
