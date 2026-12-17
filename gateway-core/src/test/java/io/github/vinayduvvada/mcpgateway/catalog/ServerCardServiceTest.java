package io.github.vinayduvvada.mcpgateway.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.vinayduvvada.mcpgateway.config.GatewayProperties;
import io.github.vinayduvvada.mcpgateway.config.GatewayProperties.UpstreamServer;

class ServerCardServiceTest {

  private GatewayProperties properties(boolean securityEnabled) {
    GatewayProperties properties = new GatewayProperties();
    properties.getSecurity().setEnabled(securityEnabled);
    properties.getServerCard().setName("test-gateway");
    properties.getServerCard().setVersion("0.1.0");
    properties.getServerCard().setDescription("Test gateway card.");

    UpstreamServer weather = new UpstreamServer();
    weather.setId("weather");
    weather.setBaseUrl("http://localhost:9001/mcp");
    weather.setTools(List.of("get_forecast", "get_alerts"));

    UpstreamServer search = new UpstreamServer();
    search.setId("search");
    search.setBaseUrl("http://localhost:9002/mcp");
    search.setTools(List.of("search_*"));

    properties.setUpstreams(List.of(weather, search));
    return properties;
  }

  @Test
  void cardListsEveryDeclaredUpstreamTool() {
    ServerCard card = new ServerCardService(properties(false)).buildCard("http://localhost:8080/mcp");

    assertThat(card.name()).isEqualTo("test-gateway");
    assertThat(card.version()).isEqualTo("0.1.0");
    assertThat(card.mcpEndpoint()).isEqualTo("http://localhost:8080/mcp");
    assertThat(card.tools()).extracting(ServerCard.CardTool::name)
        .containsExactly("get_forecast", "get_alerts", "search_*");
    assertThat(card.tools()).extracting(ServerCard.CardTool::upstreamId)
        .containsExactly("weather", "weather", "search");
  }

  @Test
  void cardReportsNoAuthWhenSecurityIsOff() {
    ServerCard card = new ServerCardService(properties(false)).buildCard("http://localhost:8080/mcp");

    assertThat(card.authTypes()).containsExactly("none");
  }

  @Test
  void cardReportsOAuthWhenSecurityIsOn() {
    ServerCard card = new ServerCardService(properties(true)).buildCard("http://localhost:8080/mcp");

    assertThat(card.authTypes()).containsExactly("oauth2");
  }

  @Test
  void catalogWrapsTheGatewayCard() {
    ServerCardService.AiCatalog catalog =
        new ServerCardService(properties(false)).buildCatalog("http://localhost:8080/mcp");

    assertThat(catalog.servers()).hasSize(1);
    assertThat(catalog.servers().get(0).name()).isEqualTo("test-gateway");
  }

  @Test
  void cardWithNoUpstreamsHasNoTools() {
    ServerCard card = new ServerCardService(new GatewayProperties()).buildCard("http://localhost:8080/mcp");

    assertThat(card.tools()).isEmpty();
  }
}
