package io.github.vinayduvvada.mcpgateway.audit;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.function.Consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

/**
 * Writes one structured JSON audit line per MCP tool call. The sink defaults to a dedicated
 * {@code mcp.gateway.audit} logger so the records can be shipped to a SIEM without mixing
 * with application logs; tests supply their own sink.
 */
public class AuditLogger {

  private static final Logger AUDIT_LOG = LoggerFactory.getLogger("mcp.gateway.audit");

  private final ObjectMapper mapper;
  private final Consumer<String> sink;

  public AuditLogger() {
    this(line -> AUDIT_LOG.info("{}", line));
  }

  public AuditLogger(Consumer<String> sink) {
    this.sink = sink == null ? line -> AUDIT_LOG.info("{}", line) : sink;
    this.mapper = new ObjectMapper();
    this.mapper.registerModule(new JavaTimeModule());
    this.mapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
  }

  public void log(AuditRecord record) {
    try {
      sink.accept(mapper.writeValueAsString(record));
    } catch (JsonProcessingException | RuntimeException e) {
      AUDIT_LOG.warn("Failed to write audit record for tool {}", record == null ? null : record.tool(), e);
    }
  }

  /**
   * Hash the raw request body so the audit trail can prove what was sent without storing arguments.
   */
  public static String hashArguments(byte[] body) {
    if (body == null || body.length == 0) {
      return null;
    }
    try {
      byte[] digest = MessageDigest.getInstance("SHA-256").digest(body);
      return HexFormat.of().formatHex(digest);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is required for audit hashing", e);
    }
  }

  public static String hashArguments(String body) {
    if (body == null) {
      return null;
    }
    return hashArguments(body.getBytes(StandardCharsets.UTF_8));
  }
}
