package io.github.vinayduvvada.mcpgateway.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;

import jakarta.servlet.http.HttpServletRequest;

/**
 * OAuth 2.1 resource server security. Active only when {@code mcp.gateway.security.enabled}
 * is true; the issuer is configured through the standard Spring property
 * {@code spring.security.oauth2.resourceserver.jwt.issuer-uri}. The chain matches only
 * gateway paths so a host application keeps control of its own endpoints. The catalog
 * and protected resource metadata stay public.
 */
@Configuration
@ConditionalOnProperty(prefix = "mcp.gateway.security", name = "enabled", havingValue = "true")
public class GatewaySecurityConfig {

  private final GatewayProperties properties;

  public GatewaySecurityConfig(GatewayProperties properties) {
    this.properties = properties;
  }

  @Bean
  @Order(Ordered.HIGHEST_PRECEDENCE)
  @ConditionalOnMissingBean(SecurityFilterChain.class)
  public SecurityFilterChain gatewaySecurityFilterChain(HttpSecurity http) throws Exception {
    http
        .securityMatcher("/mcp", "/server-card.json", "/.well-known/ai-catalog.json",
            "/.well-known/oauth-protected-resource")
        .csrf(AbstractHttpConfigurer::disable)
        .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(auth -> auth
            .requestMatchers("/.well-known/ai-catalog.json", "/server-card.json",
                "/.well-known/oauth-protected-resource").permitAll()
            .anyRequest().authenticated())
        .oauth2ResourceServer(oauth2 -> oauth2
            .authenticationEntryPoint(resourceMetadataEntryPoint())
            .jwt(jwt -> jwt.jwtAuthenticationConverter(new GatewayJwtAuthenticationConverter())));
    return http.build();
  }

  private AuthenticationEntryPoint resourceMetadataEntryPoint() {
    BearerTokenAuthenticationEntryPoint delegate = new BearerTokenAuthenticationEntryPoint();
    return (request, response, exception) -> {
      delegate.commence(request, response, exception);
      String challenge = response.getHeader("WWW-Authenticate");
      if (challenge != null && !challenge.contains("resource_metadata")) {
        response.setHeader("WWW-Authenticate",
            challenge + ", resource_metadata=\"" + metadataUrl(request) + "\"");
      }
    };
  }

  private String metadataUrl(HttpServletRequest request) {
    String publicBaseUrl = properties.getServerCard().getPublicBaseUrl();
    if (publicBaseUrl != null && !publicBaseUrl.isBlank()) {
      String base = publicBaseUrl.endsWith("/") ? publicBaseUrl.substring(0, publicBaseUrl.length() - 1) : publicBaseUrl;
      if (base.endsWith("/mcp")) {
        base = base.substring(0, base.length() - "/mcp".length());
      }
      return base + "/.well-known/oauth-protected-resource";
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
    return base.append("/.well-known/oauth-protected-resource").toString();
  }
}
