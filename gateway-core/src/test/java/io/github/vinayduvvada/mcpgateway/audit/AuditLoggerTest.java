package io.github.vinayduvvada.mcpgateway.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

class AuditLoggerTest {

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void writesOneJsonLinePerCall() throws Exception {
    List<String> lines = new ArrayList<>();
    AuditLogger logger = new AuditLogger(lines::add);

    logger.log(new AuditRecord(Instant.parse("2026-12-10T10:00:00Z"), "req-1", "alice",
        "tools/call", "get_forecast", "weather", "ALLOWED", 200, 42L, "abc123", null));

    assertThat(lines).hasSize(1);
    JsonNode json = mapper.readTree(lines.get(0));
    assertThat(json.get("caller").asText()).isEqualTo("alice");
    assertThat(json.get("method").asText()).isEqualTo("tools/call");
    assertThat(json.get("tool").asText()).isEqualTo("get_forecast");
    assertThat(json.get("upstreamId").asText()).isEqualTo("weather");
    assertThat(json.get("decision").asText()).isEqualTo("ALLOWED");
    assertThat(json.get("statusCode").asInt()).isEqualTo(200);
    assertThat(json.get("latencyMs").asLong()).isEqualTo(42L);
    assertThat(json.get("argumentsHash").asText()).isEqualTo("abc123");
    assertThat(json.get("requestId").asText()).isEqualTo("req-1");
  }

  @Test
  void deniedCallRecordsDecisionAndError() throws Exception {
    List<String> lines = new ArrayList<>();
    AuditLogger logger = new AuditLogger(lines::add);

    logger.log(new AuditRecord(Instant.now(), "req-2", "bob",
        "tools/call", "admin_purge", null, "DENIED", 403, 3L, null, "DENIED"));

    JsonNode json = mapper.readTree(lines.get(0));
    assertThat(json.get("decision").asText()).isEqualTo("DENIED");
    assertThat(json.get("statusCode").asInt()).isEqualTo(403);
    assertThat(json.get("upstreamId").isNull()).isTrue();
  }

  @Test
  void argumentHashIsStableAndHidesContent() {
    String first = AuditLogger.hashArguments("{\"name\":\"get_forecast\"}");
    String second = AuditLogger.hashArguments("{\"name\":\"get_forecast\"}");

    assertThat(first).isEqualTo(second);
    assertThat(first).hasSize(64);
    assertThat(first).doesNotContain("get_forecast");
    assertThat(AuditLogger.hashArguments("{\"name\":\"other\"}")).isNotEqualTo(first);
    assertThat(AuditLogger.hashArguments((byte[]) null)).isNull();
    assertThat(AuditLogger.hashArguments(new byte[0])).isNull();
  }

  @Test
  void sinkFailureDoesNotEscape() {
    AuditLogger logger = new AuditLogger(line -> {
      throw new IllegalStateException("sink down");
    });

    logger.log(new AuditRecord(Instant.now(), "req-3", "alice", "tools/call", "get_forecast",
        "weather", "ALLOWED", 200, 1L, null, null));
  }
}
