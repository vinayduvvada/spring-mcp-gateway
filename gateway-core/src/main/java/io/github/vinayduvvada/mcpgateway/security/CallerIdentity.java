package io.github.vinayduvvada.mcpgateway.security;

import java.util.List;

/**
 * Identity of the caller, extracted from the bearer token by the gateway. Kept free of
 * Spring Security types so the access check stays unit testable.
 */
public record CallerIdentity(String subject, List<String> roles, List<String> scopes) {

  public CallerIdentity {
    subject = subject == null || subject.isBlank() ? "anonymous" : subject;
    roles = roles == null ? List.of() : List.copyOf(roles);
    scopes = scopes == null ? List.of() : List.copyOf(scopes);
  }

  public static CallerIdentity anonymous() {
    return new CallerIdentity("anonymous", List.of(), List.of());
  }
}
