package io.github.vinayduvvada.mcpgateway.config;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;

import io.github.vinayduvvada.mcpgateway.audit.AuditLogger;
import io.github.vinayduvvada.mcpgateway.catalog.CatalogController;
import io.github.vinayduvvada.mcpgateway.catalog.OAuthProtectedResourceController;
import io.github.vinayduvvada.mcpgateway.catalog.ServerCardService;
import io.github.vinayduvvada.mcpgateway.federation.GatewayController;
import io.github.vinayduvvada.mcpgateway.federation.UpstreamMcpClient;
import io.github.vinayduvvada.mcpgateway.routing.McpRouteResolver;
import io.github.vinayduvvada.mcpgateway.security.ToolAccessChecker;

/**
 * Auto-configuration for the MCP gateway. Importing the starter is enough: a Spring Boot
 * application gets the gateway endpoint, the catalog endpoints, routing, RBAC, and audit
 * logging with no extra code. Disable everything with {@code mcp.gateway.enabled=false}.
 * Every bean backs off when the application defines its own.
 */
@AutoConfiguration
@EnableConfigurationProperties(GatewayProperties.class)
@Import({GatewaySecurityConfig.class, GatewayPermissiveSecurityConfig.class})
@ConditionalOnProperty(prefix = "mcp.gateway", name = "enabled", havingValue = "true", matchIfMissing = true)
public class McpGatewayAutoConfiguration {

  @Bean
  @ConditionalOnMissingBean
  public McpRouteResolver mcpRouteResolver(GatewayProperties properties) {
    return new McpRouteResolver(properties);
  }

  @Bean
  @ConditionalOnMissingBean
  public ToolAccessChecker toolAccessChecker(GatewayProperties properties) {
    return new ToolAccessChecker(properties);
  }

  @Bean
  @ConditionalOnMissingBean
  public AuditLogger auditLogger() {
    return new AuditLogger();
  }

  @Bean
  @ConditionalOnMissingBean
  public UpstreamMcpClient upstreamMcpClient(GatewayProperties properties) {
    return new UpstreamMcpClient(properties);
  }

  @Bean
  @ConditionalOnMissingBean
  public ServerCardService serverCardService(GatewayProperties properties) {
    return new ServerCardService(properties);
  }

  @Bean
  @ConditionalOnMissingBean
  public CatalogController catalogController(ServerCardService serverCardService, GatewayProperties properties) {
    return new CatalogController(serverCardService, properties);
  }

  @Bean
  @ConditionalOnMissingBean
  @ConditionalOnProperty(prefix = "mcp.gateway.security", name = "enabled", havingValue = "true")
  public OAuthProtectedResourceController oauthProtectedResourceController(GatewayProperties properties,
      Environment environment) {
    return new OAuthProtectedResourceController(properties, environment);
  }

  @Bean(name = "mcpGatewayToolsListExecutor", destroyMethod = "shutdown")
  @ConditionalOnMissingBean(name = "mcpGatewayToolsListExecutor")
  public ExecutorService mcpGatewayToolsListExecutor() {
    AtomicInteger counter = new AtomicInteger();
    ThreadFactory factory = runnable -> {
      Thread thread = new Thread(runnable, "mcp-gateway-tools-list-" + counter.incrementAndGet());
      thread.setDaemon(true);
      return thread;
    };
    return Executors.newFixedThreadPool(8, factory);
  }

  @Bean
  @ConditionalOnMissingBean
  public GatewayController gatewayController(McpRouteResolver routeResolver, ToolAccessChecker accessChecker,
      UpstreamMcpClient upstreamClient, AuditLogger auditLogger, GatewayProperties properties,
      @Qualifier("mcpGatewayToolsListExecutor") ExecutorService mcpGatewayToolsListExecutor) {
    return new GatewayController(routeResolver, accessChecker, upstreamClient, auditLogger, properties,
        mcpGatewayToolsListExecutor);
  }

  @Bean
  @ConditionalOnMissingBean(name = "mcpGatewayRequestSizeFilter")
  public FilterRegistrationBean<GatewayRequestSizeFilter> mcpGatewayRequestSizeFilter(GatewayProperties properties) {
    FilterRegistrationBean<GatewayRequestSizeFilter> registration =
        new FilterRegistrationBean<>(new GatewayRequestSizeFilter(properties));
    registration.addUrlPatterns("/mcp");
    registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
    return registration;
  }
}
