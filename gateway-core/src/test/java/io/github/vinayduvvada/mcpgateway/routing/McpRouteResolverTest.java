package io.github.vinayduvvada.mcpgateway.routing;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.vinayduvvada.mcpgateway.config.GatewayProperties.UpstreamServer;

class McpRouteResolverTest {

  private static UpstreamServer upstream(String id, String... tools) {
    UpstreamServer server = new UpstreamServer();
    server.setId(id);
    server.setBaseUrl("http://localhost:9000/" + id + "/mcp");
    server.setTools(List.of(tools));
    return server;
  }

  private final McpRouteResolver resolver = new McpRouteResolver(List.of(
      upstream("weather", "get_forecast", "get_alerts"),
      upstream("search", "search_*")));

  @Test
  void resolvesExactToolName() {
    RouteResolution resolution = resolver.resolveToolCall("get_forecast");

    assertThat(resolution.resolved()).isTrue();
    assertThat(resolution.upstream().getId()).isEqualTo("weather");
  }

  @Test
  void resolvesWildcardPrefix() {
    RouteResolution resolution = resolver.resolveToolCall("search_repos");

    assertThat(resolution.resolved()).isTrue();
    assertThat(resolution.upstream().getId()).isEqualTo("search");
  }

  @Test
  void wildcardDoesNotMatchOtherPrefixes() {
    RouteResolution resolution = resolver.resolveToolCall("fetch_page");

    assertThat(resolution.resolved()).isFalse();
    assertThat(resolution.reason()).contains("fetch_page");
  }

  @Test
  void missingToolNameIsUnresolved() {
    assertThat(resolver.resolveToolCall(null).resolved()).isFalse();
    assertThat(resolver.resolveToolCall("  ").resolved()).isFalse();
  }

  @Test
  void unknownToolIsUnresolved() {
    RouteResolution resolution = resolver.resolveToolCall("delete_everything");

    assertThat(resolution.resolved()).isFalse();
    assertThat(resolution.upstream()).isNull();
  }

  @Test
  void toolsListFansOutToEveryUpstream() {
    assertThat(resolver.resolveToolsList()).extracting(UpstreamServer::getId)
        .containsExactly("weather", "search");
  }

  @Test
  void patternMatchingRules() {
    assertThat(McpRouteResolver.matches("search_*", "search_repos")).isTrue();
    assertThat(McpRouteResolver.matches("search_*", "search")).isFalse();
    assertThat(McpRouteResolver.matches("search_*", "other")).isFalse();
    assertThat(McpRouteResolver.matches("get_forecast", "get_forecast")).isTrue();
    assertThat(McpRouteResolver.matches("get_forecast", "get_alerts")).isFalse();
    assertThat(McpRouteResolver.matches(null, "get_forecast")).isFalse();
  }
}
