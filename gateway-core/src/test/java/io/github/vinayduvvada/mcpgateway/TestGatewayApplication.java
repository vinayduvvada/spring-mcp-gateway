package io.github.vinayduvvada.mcpgateway;

import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Minimal boot application so slice tests have a @SpringBootConfiguration to anchor on.
 */
@SpringBootApplication(scanBasePackages = "io.github.vinayduvvada.mcpgateway.testapp")
public class TestGatewayApplication {
}
