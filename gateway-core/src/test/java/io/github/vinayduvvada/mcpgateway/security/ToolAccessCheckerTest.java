package io.github.vinayduvvada.mcpgateway.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.vinayduvvada.mcpgateway.config.GatewayProperties.ToolAccessRule;

class ToolAccessCheckerTest {

  private static ToolAccessRule rule(String tool, List<String> roles, List<String> scopes) {
    ToolAccessRule rule = new ToolAccessRule();
    rule.setTool(tool);
    rule.setRoles(roles);
    rule.setScopes(scopes);
    return rule;
  }

  private final ToolAccessChecker checker = new ToolAccessChecker(List.of(
      rule("search_*", List.of("mcp-user"), List.of()),
      rule("admin_*", List.of("mcp-admin"), List.of()),
      rule("billing_*", List.of(), List.of("billing:read"))));

  @Test
  void allowsCallerWithRequiredRole() {
    AccessDecision decision = checker.check(
        new CallerIdentity("alice", List.of("mcp-user"), List.of()), "search_repos");

    assertThat(decision.allowed()).isTrue();
  }

  @Test
  void deniesCallerWithoutRequiredRole() {
    AccessDecision decision = checker.check(
        new CallerIdentity("bob", List.of("mcp-user"), List.of()), "admin_purge");

    assertThat(decision.allowed()).isFalse();
    assertThat(decision.reason()).contains("role");
  }

  @Test
  void allowsCallerWithRequiredScope() {
    AccessDecision decision = checker.check(
        new CallerIdentity("carol", List.of(), List.of("billing:read")), "billing_export");

    assertThat(decision.allowed()).isTrue();
  }

  @Test
  void deniesCallerWithoutRequiredScope() {
    AccessDecision decision = checker.check(
        new CallerIdentity("dave", List.of("mcp-user"), List.of()), "billing_export");

    assertThat(decision.allowed()).isFalse();
    assertThat(decision.reason()).contains("scope");
  }

  @Test
  void deniesToolWithNoRuleByDefault() {
    AccessDecision decision = checker.check(
        new CallerIdentity("alice", List.of("mcp-admin"), List.of()), "unlisted_tool");

    assertThat(decision.allowed()).isFalse();
    assertThat(decision.reason()).contains("No access rule");
  }

  @Test
  void firstMatchingRuleWins() {
    ToolAccessChecker ordered = new ToolAccessChecker(List.of(
        rule("search_*", List.of("mcp-admin"), List.of()),
        rule("search_*", List.of("mcp-user"), List.of())));
    CallerIdentity user = new CallerIdentity("erin", List.of("mcp-user"), List.of());

    assertThat(ordered.check(user, "search_repos").allowed()).isFalse();
  }

  @Test
  void deniesBlankToolName() {
    assertThat(checker.check(CallerIdentity.anonymous(), null).allowed()).isFalse();
  }

  @Test
  void wildcardOnlyRuleAndNullListsAreSafe() {
    ToolAccessRule rule = rule("*", null, null);
    ToolAccessChecker wildcard = new ToolAccessChecker(List.of(rule));

    assertThat(wildcard.check(null, "anything").allowed()).isTrue();
  }
}
