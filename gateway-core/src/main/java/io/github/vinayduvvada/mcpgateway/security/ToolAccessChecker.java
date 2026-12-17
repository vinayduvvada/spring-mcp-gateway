package io.github.vinayduvvada.mcpgateway.security;

import java.util.List;

import io.github.vinayduvvada.mcpgateway.config.GatewayProperties;
import io.github.vinayduvvada.mcpgateway.config.GatewayProperties.ToolAccessRule;
import io.github.vinayduvvada.mcpgateway.routing.McpRouteResolver;

/**
 * Per-tool role based access control. Rules are matched in order and the first rule whose
 * tool pattern matches wins. A tool with no matching rule is denied by default.
 */
public class ToolAccessChecker {

  private final List<ToolAccessRule> rules;

  public ToolAccessChecker(GatewayProperties properties) {
    this(properties.getRbac());
  }

  public ToolAccessChecker(List<ToolAccessRule> rules) {
    this.rules = rules == null ? List.of() : List.copyOf(rules);
    for (ToolAccessRule rule : this.rules) {
      GatewayProperties.validateToolPattern(rule.getTool(), "rbac tool pattern");
    }
  }

  public AccessDecision check(CallerIdentity caller, String toolName) {
    CallerIdentity effectiveCaller = caller == null ? CallerIdentity.anonymous() : caller;
    if (toolName == null || toolName.isBlank()) {
      return AccessDecision.denied("Tool name is required");
    }
    for (ToolAccessRule rule : rules) {
      if (McpRouteResolver.matches(rule.getTool(), toolName)) {
        return checkAgainstRule(effectiveCaller, rule, toolName);
      }
    }
    return AccessDecision.denied("No access rule covers tool: " + toolName);
  }

  private AccessDecision checkAgainstRule(CallerIdentity caller, ToolAccessRule rule, String toolName) {
    List<String> requiredRoles = rule.getRoles() == null ? List.of() : rule.getRoles();
    List<String> requiredScopes = rule.getScopes() == null ? List.of() : rule.getScopes();
    if (!requiredRoles.isEmpty() && requiredRoles.stream().noneMatch(caller.roles()::contains)) {
      return AccessDecision.denied("Caller lacks a required role for tool: " + toolName);
    }
    if (!requiredScopes.isEmpty() && requiredScopes.stream().noneMatch(caller.scopes()::contains)) {
      return AccessDecision.denied("Caller lacks a required scope for tool: " + toolName);
    }
    return AccessDecision.allowed("Caller satisfies the access rule for tool: " + toolName);
  }
}
