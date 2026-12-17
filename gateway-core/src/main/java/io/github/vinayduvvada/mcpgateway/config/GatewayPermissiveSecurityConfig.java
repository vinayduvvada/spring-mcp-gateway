package io.github.vinayduvvada.mcpgateway.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Permissive chain used when gateway security is off (the default). Without it, Spring Boot
 * would install its default chain and require a login for every endpoint, including the
 * public catalog. The chain matches only gateway paths. Per-tool RBAC still applies in
 * the gateway controller.
 */
@Configuration
@ConditionalOnProperty(prefix = "mcp.gateway.security", name = "enabled", havingValue = "false", matchIfMissing = true)
public class GatewayPermissiveSecurityConfig {

  @Bean
  @Order(Ordered.HIGHEST_PRECEDENCE)
  @ConditionalOnMissingBean(SecurityFilterChain.class)
  public SecurityFilterChain gatewayPermissiveFilterChain(HttpSecurity http) throws Exception {
    http
        .securityMatcher("/mcp", "/server-card.json", "/.well-known/ai-catalog.json",
            "/.well-known/oauth-protected-resource")
        .csrf(AbstractHttpConfigurer::disable)
        .authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
    return http.build();
  }
}
