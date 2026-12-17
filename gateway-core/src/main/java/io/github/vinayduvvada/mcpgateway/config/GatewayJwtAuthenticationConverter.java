package io.github.vinayduvvada.mcpgateway.config;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;

/**
 * Maps the role and scope claim shapes used by common identity providers to Spring
 * authorities. Scopes come from {@code scope} and {@code scp}. Roles come from
 * {@code roles}, {@code role}, Keycloak {@code realm_access.roles}, and Keycloak
 * {@code resource_access.*.roles}.
 */
public class GatewayJwtAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {

  @Override
  public AbstractAuthenticationToken convert(Jwt jwt) {
    return new JwtAuthenticationToken(jwt, extractAuthorities(jwt));
  }

  /**
   * Extract normalized {@code ROLE_} and {@code SCOPE_} authorities from one JWT.
   */
  public static Set<GrantedAuthority> extractAuthorities(Jwt jwt) {
    Set<GrantedAuthority> authorities = new LinkedHashSet<>();
    if (jwt == null) {
      return authorities;
    }
    authorities.addAll(new JwtGrantedAuthoritiesConverter().convert(jwt));
    addClaimValues(authorities, jwt.getClaim("scp"), "SCOPE_");
    addClaimValues(authorities, jwt.getClaim("roles"), "ROLE_");
    addClaimValues(authorities, jwt.getClaim("role"), "ROLE_");
    addClaimValues(authorities, jwt.getClaim("authorities"), "");
    Object realmAccess = jwt.getClaim("realm_access");
    if (realmAccess instanceof Map<?, ?> realm) {
      addClaimValues(authorities, realm.get("roles"), "ROLE_");
    }
    Object resourceAccess = jwt.getClaim("resource_access");
    if (resourceAccess instanceof Map<?, ?> resources) {
      for (Object resource : resources.values()) {
        if (resource instanceof Map<?, ?> resourceMap) {
          addClaimValues(authorities, resourceMap.get("roles"), "ROLE_");
        }
      }
    }
    return authorities;
  }

  private static void addClaimValues(Set<GrantedAuthority> authorities, Object claim, String prefix) {
    if (claim instanceof String text) {
      for (String value : text.split("[\\s,]+")) {
        addAuthority(authorities, value, prefix);
      }
    } else if (claim instanceof Collection<?> values) {
      for (Object value : values) {
        if (value instanceof String text) {
          addAuthority(authorities, text, prefix);
        }
      }
    }
  }

  private static void addAuthority(Set<GrantedAuthority> authorities, String value, String prefix) {
    if (value == null || value.isBlank()) {
      return;
    }
    String authority = value.trim();
    if (!prefix.isEmpty() && !authority.startsWith(prefix)) {
      authority = prefix + authority;
    }
    authorities.add(new SimpleGrantedAuthority(authority));
  }
}
