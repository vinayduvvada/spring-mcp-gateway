package io.github.vinayduvvada.mcpgateway.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class JwtAuthIntegrationTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static HttpServer oidc;
  private static HttpServer upstream;
  private static String issuer;
  private static KeyPair signingKeys;
  private static KeyPair wrongKeys;

  @Autowired
  private TestRestTemplate rest;

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) throws Exception {
    KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
    generator.initialize(2048);
    signingKeys = generator.generateKeyPair();
    wrongKeys = generator.generateKeyPair();

    oidc = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    oidc.setExecutor(Executors.newCachedThreadPool());
    issuer = "http://127.0.0.1:" + oidc.getAddress().getPort();
    oidc.createContext("/.well-known/openid-configuration", exchange -> respond(exchange, 200,
        "{\"issuer\":\"" + issuer + "\",\"jwks_uri\":\"" + issuer + "/jwks\","
            + "\"authorization_endpoint\":\"" + issuer + "/authorize\","
            + "\"token_endpoint\":\"" + issuer + "/token\","
            + "\"response_types_supported\":[\"code\"],\"subject_types_supported\":[\"public\"],"
            + "\"id_token_signing_alg_values_supported\":[\"RS256\"]}"));
    oidc.createContext("/jwks", exchange -> respond(exchange, 200, jwks()));
    oidc.start();

    upstream = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    upstream.setExecutor(Executors.newCachedThreadPool());
    upstream.createContext("/mcp", exchange -> {
      exchange.getRequestBody().readAllBytes();
      respond(exchange, 200,
          "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{\"content\":[{\"type\":\"text\",\"text\":\"upstream ok\"}],\"isError\":false}}");
    });
    upstream.start();
    String upstreamUrl = "http://127.0.0.1:" + upstream.getAddress().getPort() + "/mcp";

    registry.add("mcp.gateway.security.enabled", () -> "true");
    registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> issuer);
    registry.add("mcp.gateway.upstreams[0].id", () -> "weather");
    registry.add("mcp.gateway.upstreams[0].base-url", () -> upstreamUrl);
    registry.add("mcp.gateway.upstreams[0].protocol", () -> "MODERN");
    registry.add("mcp.gateway.upstreams[0].tools[0]", () -> "get_*");
    registry.add("mcp.gateway.upstreams[0].tools[1]", () -> "search_*");
    registry.add("mcp.gateway.rbac[0].tool", () -> "get_*");
    registry.add("mcp.gateway.rbac[0].scopes[0]", () -> "mcp:read");
    registry.add("mcp.gateway.rbac[1].tool", () -> "search_*");
    registry.add("mcp.gateway.rbac[1].roles[0]", () -> "mcp-user");
  }

  @AfterAll
  static void stopServers() {
    if (oidc != null) {
      oidc.stop(0);
    }
    if (upstream != null) {
      upstream.stop(0);
    }
  }

  private static void respond(HttpExchange exchange, int status, String body) throws IOException {
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, bytes.length);
    exchange.getResponseBody().write(bytes);
    exchange.close();
  }

  private static String base64Url(byte[] bytes) {
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  private static String unsigned(BigInteger value) {
    byte[] bytes = value.toByteArray();
    if (bytes.length > 1 && bytes[0] == 0) {
      byte[] trimmed = new byte[bytes.length - 1];
      System.arraycopy(bytes, 1, trimmed, 0, trimmed.length);
      bytes = trimmed;
    }
    return base64Url(bytes);
  }

  private static String jwks() {
    RSAPublicKey key = (RSAPublicKey) signingKeys.getPublic();
    return "{\"keys\":[{\"kty\":\"RSA\",\"use\":\"sig\",\"alg\":\"RS256\",\"kid\":\"test-key\",\"n\":\""
        + unsigned(key.getModulus()) + "\",\"e\":\"" + unsigned(key.getPublicExponent()) + "\"}]}";
  }

  private static String token(Map<String, Object> claims, PrivateKey key) throws Exception {
    Map<String, Object> header = Map.of("alg", "RS256", "typ", "JWT", "kid", "test-key");
    String encodedHeader = base64Url(MAPPER.writeValueAsBytes(header));
    String encodedPayload = base64Url(MAPPER.writeValueAsBytes(claims));
    String signingInput = encodedHeader + "." + encodedPayload;
    Signature signature = Signature.getInstance("SHA256withRSA");
    signature.initSign(key);
    signature.update(signingInput.getBytes(StandardCharsets.UTF_8));
    return signingInput + "." + base64Url(signature.sign());
  }

  private static Map<String, Object> claims(Instant expiresAt) {
    Map<String, Object> claims = new LinkedHashMap<>();
    claims.put("iss", issuer);
    claims.put("sub", "alice");
    claims.put("iat", Instant.now().getEpochSecond());
    claims.put("exp", expiresAt.getEpochSecond());
    return claims;
  }

  private ResponseEntity<String> call(String tool, String bearerToken) {
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    headers.set("Mcp-Method", "tools/call");
    headers.set("Mcp-Name", tool);
    if (bearerToken != null) {
      headers.setBearerAuth(bearerToken);
    }
    String json = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\""
        + tool + "\",\"arguments\":{}}}";
    return rest.postForEntity("/mcp", new HttpEntity<>(json, headers), String.class);
  }

  @Test
  void noTokenIs401WithResourceMetadataChallenge() {
    ResponseEntity<String> response = call("get_forecast", null);

    assertThat(response.getStatusCode().value()).isEqualTo(401);
    assertThat(response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE))
        .contains("resource_metadata", "/.well-known/oauth-protected-resource");
  }

  @Test
  void wrongScopeAndWrongRoleAre403() throws Exception {
    Map<String, Object> claims = claims(Instant.now().plusSeconds(300));
    claims.put("scope", "other:read");
    claims.put("roles", List.of("viewer"));
    String token = token(claims, signingKeys.getPrivate());

    assertThat(call("get_forecast", token).getStatusCode().value()).isEqualTo(403);
    assertThat(call("search_repos", token).getStatusCode().value()).isEqualTo(403);
  }

  @Test
  void rightScopeAndRightRoleSucceed() throws Exception {
    Map<String, Object> scopeClaims = claims(Instant.now().plusSeconds(300));
    scopeClaims.put("scope", "mcp:read");
    ResponseEntity<String> byScope = call("get_forecast", token(scopeClaims, signingKeys.getPrivate()));

    Map<String, Object> roleClaims = claims(Instant.now().plusSeconds(300));
    roleClaims.put("roles", List.of("mcp-user"));
    ResponseEntity<String> byRole = call("search_repos", token(roleClaims, signingKeys.getPrivate()));

    Map<String, Object> keycloakClaims = claims(Instant.now().plusSeconds(300));
    keycloakClaims.put("realm_access", Map.of("roles", List.of("mcp-user")));
    ResponseEntity<String> byKeycloakRole = call("search_repos", token(keycloakClaims, signingKeys.getPrivate()));

    assertThat(byScope.getStatusCode().value()).isEqualTo(200);
    assertThat(byScope.getBody()).contains("upstream ok");
    assertThat(byRole.getStatusCode().value()).isEqualTo(200);
    assertThat(byKeycloakRole.getStatusCode().value()).isEqualTo(200);
  }

  @Test
  void expiredAndBadSignatureTokensAre401() throws Exception {
    Map<String, Object> expired = claims(Instant.now().minusSeconds(60));
    expired.put("scope", "mcp:read");
    Map<String, Object> valid = claims(Instant.now().plusSeconds(300));
    valid.put("scope", "mcp:read");

    assertThat(call("get_forecast", token(expired, signingKeys.getPrivate())).getStatusCode().value())
        .isEqualTo(401);
    assertThat(call("get_forecast", token(valid, wrongKeys.getPrivate())).getStatusCode().value())
        .isEqualTo(401);
  }

  @Test
  void metadataAndCatalogArePublic() {
    ResponseEntity<String> metadata = rest.getForEntity("/.well-known/oauth-protected-resource", String.class);
    assertThat(metadata.getStatusCode().value()).isEqualTo(200);
    assertThat(metadata.getBody()).contains(issuer, "mcp:read", "bearer_methods_supported");
    assertThat(rest.getForEntity("/server-card.json", String.class).getStatusCode().value()).isEqualTo(200);
    assertThat(rest.getForEntity("/.well-known/ai-catalog.json", String.class).getStatusCode().value())
        .isEqualTo(200);
  }
}
