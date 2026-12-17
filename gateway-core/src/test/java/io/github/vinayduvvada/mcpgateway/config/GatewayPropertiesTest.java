package io.github.vinayduvvada.mcpgateway.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.vinayduvvada.mcpgateway.config.GatewayProperties.ToolAccessRule;
import io.github.vinayduvvada.mcpgateway.config.GatewayProperties.UpstreamServer;

class GatewayPropertiesTest {

  private static UpstreamServer upstream(String id, String url, String... tools) {
    UpstreamServer server = new UpstreamServer();
    server.setId(id);
    server.setBaseUrl(url);
    server.setTools(List.of(tools));
    return server;
  }

  @Test
  void validConfigurationPasses() {
    GatewayProperties properties = new GatewayProperties();
    properties.setUpstreams(List.of(upstream("weather", "https://example.com/mcp", "get_*")));
    ToolAccessRule rule = new ToolAccessRule();
    rule.setTool("get_*");
    rule.setRoles(List.of("mcp-user"));
    properties.setRbac(List.of(rule));
    properties.getServerCard().setPublicBaseUrl("https://gateway.example.com/base/");

    properties.validate();

    assertThat(properties.getServerCard().getPublicBaseUrl()).isEqualTo("https://gateway.example.com/base");
    assertThat(properties.getSecurity().isForwardAuthorization()).isFalse();
  }

  @Test
  void duplicateUpstreamIdsFailFast() {
    GatewayProperties properties = new GatewayProperties();
    properties.setUpstreams(List.of(
        upstream("weather", "http://localhost:9001/mcp", "get_forecast"),
        upstream("weather", "http://localhost:9002/mcp", "get_alerts")));

    assertThatThrownBy(properties::validate).hasMessageContaining("Duplicate upstream id");
  }

  @Test
  void exactToolDeclaredByTwoUpstreamsFailsFast() {
    GatewayProperties properties = new GatewayProperties();
    properties.setUpstreams(List.of(
        upstream("one", "http://localhost:9001/mcp", "search"),
        upstream("two", "http://localhost:9002/mcp", "search")));

    assertThatThrownBy(properties::validate).hasMessageContaining("declared by both");
  }

  @Test
  void unsafeUpstreamUrlsFailFast() {
    GatewayProperties properties = new GatewayProperties();
    properties.setUpstreams(List.of(upstream("weather", "file:///etc/passwd", "get_*")));

    assertThatThrownBy(properties::validate).hasMessageContaining("must use http or https");
  }

  @Test
  void invalidToolPatternsFailFast() {
    GatewayProperties properties = new GatewayProperties();
    properties.setUpstreams(List.of(upstream("weather", "http://localhost:9001/mcp", "get_*_now")));

    assertThatThrownBy(properties::validate).hasMessageContaining("prefix ending in one *");
  }

  @Test
  void nonPositiveLimitsAndTimeoutsFailFast() {
    GatewayProperties properties = new GatewayProperties();
    properties.setMaxRequestBytes(0);
    assertThatThrownBy(properties::validate).hasMessageContaining("max-request-bytes");

    properties.setMaxRequestBytes(1024);
    properties.getUpstream().setReadTimeout(Duration.ZERO);
    assertThatThrownBy(properties::validate).hasMessageContaining("read-timeout");
  }
}
