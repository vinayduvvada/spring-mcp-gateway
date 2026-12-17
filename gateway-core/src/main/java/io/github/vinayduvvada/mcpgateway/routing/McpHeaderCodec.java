package io.github.vinayduvvada.mcpgateway.routing;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.regex.Pattern;

/**
 * Encodes and decodes MCP routing header values that cannot travel as plain ASCII.
 */
public final class McpHeaderCodec {

  private static final Pattern BASE64_SENTINEL = Pattern.compile("^=\\?base64\\?(.*)\\?=$");
  private static final Pattern HEADER_SAFE = Pattern.compile("^[\\x20-\\x7E]*$");

  private McpHeaderCodec() {
  }

  public static String encode(String value) {
    if (value == null) {
      return null;
    }
    if (HEADER_SAFE.matcher(value).matches() && value.equals(value.trim())
        && !BASE64_SENTINEL.matcher(value).matches()) {
      return value;
    }
    return "=?base64?" + Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8)) + "?=";
  }

  /**
   * Decode one header value, returning null for a malformed base64 sentinel.
   */
  public static String decode(String value) {
    if (value == null) {
      return null;
    }
    var matcher = BASE64_SENTINEL.matcher(value);
    if (!matcher.matches()) {
      return value;
    }
    try {
      byte[] decoded = Base64.getDecoder().decode(matcher.group(1));
      if (!Base64.getEncoder().encodeToString(decoded).equals(matcher.group(1))) {
        return null;
      }
      return new String(decoded, StandardCharsets.UTF_8);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }
}
