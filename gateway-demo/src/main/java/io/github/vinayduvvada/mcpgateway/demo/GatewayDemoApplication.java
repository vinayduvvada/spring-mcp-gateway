package io.github.vinayduvvada.mcpgateway.demo;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Demo application: runs the gateway on port 8080 fronting the two example upstreams
 * declared in application.yml. The upstreams are examples only; point them at real
 * MCP servers to see live federation.
 */
@SpringBootApplication
public class GatewayDemoApplication {

  public static void main(String[] args) {
    SpringApplication.run(GatewayDemoApplication.class, args);
  }
}
