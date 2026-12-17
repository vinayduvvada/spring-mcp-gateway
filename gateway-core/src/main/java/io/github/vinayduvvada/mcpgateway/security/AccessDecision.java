package io.github.vinayduvvada.mcpgateway.security;

/**
 * Outcome of a per-tool access check.
 */
public record AccessDecision(boolean allowed, String reason) {

  public static AccessDecision allowed(String reason) {
    return new AccessDecision(true, reason);
  }

  public static AccessDecision denied(String reason) {
    return new AccessDecision(false, reason);
  }
}
