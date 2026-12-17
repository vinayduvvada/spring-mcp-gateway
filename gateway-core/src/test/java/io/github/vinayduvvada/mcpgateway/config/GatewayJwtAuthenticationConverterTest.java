package io.github.vinayduvvada.mcpgateway.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

class GatewayJwtAuthenticationConverterTest {

  @Test
  void mapsScopeAndCommonRoleClaimShapes() {
    Jwt jwt = Jwt.withTokenValue("token")
        .header("alg", "RS256")
        .subject("alice")
        .issuedAt(Instant.now())
        .expiresAt(Instant.now().plusSeconds(300))
        .claim("scope", "mcp:read billing:read")
        .claim("scp", List.of("search:read"))
        .claim("roles", List.of("mcp-user"))
        .claim("realm_access", Map.of("roles", List.of("realm-user")))
        .claim("resource_access", Map.of("gateway", Map.of("roles", List.of("resource-admin"))))
        .build();

    assertThat(GatewayJwtAuthenticationConverter.extractAuthorities(jwt))
        .extracting(GrantedAuthority::getAuthority)
        .contains("SCOPE_mcp:read", "SCOPE_billing:read", "SCOPE_search:read",
            "ROLE_mcp-user", "ROLE_realm-user", "ROLE_resource-admin");
  }
}
