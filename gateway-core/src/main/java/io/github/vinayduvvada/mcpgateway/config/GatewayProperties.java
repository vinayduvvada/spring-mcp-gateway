package io.github.vinayduvvada.mcpgateway.config;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.boot.context.properties.ConfigurationProperties;

import jakarta.annotation.PostConstruct;

/**
 * Configuration properties for the MCP gateway, bound from {@code mcp.gateway}.
 */
@ConfigurationProperties(prefix = "mcp.gateway")
public class GatewayProperties {

  public static final String MODERN_PROTOCOL_VERSION = "2026-07-28";

  private static final Pattern UPSTREAM_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]*");
  private static final Pattern HEADER_NAME = Pattern.compile("[!#$%&'*+\\-.^_`|~0-9A-Za-z]+");

  private boolean enabled = true;
  private String protocolVersion = MODERN_PROTOCOL_VERSION;
  private int maxRequestBytes = 1024 * 1024;
  private int maxUpstreamResponseBytes = 5 * 1024 * 1024;
  private List<UpstreamServer> upstreams = new ArrayList<>();
  private List<ToolAccessRule> rbac = new ArrayList<>();
  private Security security = new Security();
  private Upstream upstream = new Upstream();
  private ServerCard serverCard = new ServerCard();
  private Audit audit = new Audit();

  public boolean isEnabled() { return enabled; }
  public void setEnabled(boolean enabled) { this.enabled = enabled; }
  public String getProtocolVersion() { return protocolVersion; }
  public void setProtocolVersion(String protocolVersion) { this.protocolVersion = protocolVersion; }
  public int getMaxRequestBytes() { return maxRequestBytes; }
  public void setMaxRequestBytes(int maxRequestBytes) { this.maxRequestBytes = maxRequestBytes; }
  public int getMaxUpstreamResponseBytes() { return maxUpstreamResponseBytes; }
  public void setMaxUpstreamResponseBytes(int maxUpstreamResponseBytes) { this.maxUpstreamResponseBytes = maxUpstreamResponseBytes; }
  public List<UpstreamServer> getUpstreams() { return upstreams; }
  public void setUpstreams(List<UpstreamServer> upstreams) { this.upstreams = upstreams == null ? new ArrayList<>() : new ArrayList<>(upstreams); }
  public List<ToolAccessRule> getRbac() { return rbac; }
  public void setRbac(List<ToolAccessRule> rbac) { this.rbac = rbac == null ? new ArrayList<>() : new ArrayList<>(rbac); }
  public Security getSecurity() { return security; }
  public void setSecurity(Security security) { this.security = security == null ? new Security() : security; }
  public Upstream getUpstream() { return upstream; }
  public void setUpstream(Upstream upstream) { this.upstream = upstream == null ? new Upstream() : upstream; }
  public ServerCard getServerCard() { return serverCard; }
  public void setServerCard(ServerCard serverCard) { this.serverCard = serverCard == null ? new ServerCard() : serverCard; }
  public Audit getAudit() { return audit; }
  public void setAudit(Audit audit) { this.audit = audit == null ? new Audit() : audit; }

  /**
   * Fail fast on configuration that would otherwise surface as a routing, security, or
   * federation error at request time.
   */
  @PostConstruct
  public void validate() {
    if (!MODERN_PROTOCOL_VERSION.equals(protocolVersion)) {
      throw new IllegalStateException("mcp.gateway.protocol-version must be " + MODERN_PROTOCOL_VERSION + " in this release");
    }
    requirePositive(maxRequestBytes, "mcp.gateway.max-request-bytes");
    requirePositive(maxUpstreamResponseBytes, "mcp.gateway.max-upstream-response-bytes");
    upstream.validate();
    serverCard.validate();

    Set<String> upstreamIds = new HashSet<>();
    Map<String, String> exactToolOwners = new HashMap<>();
    for (int i = 0; i < upstreams.size(); i++) {
      UpstreamServer server = upstreams.get(i);
      String path = "mcp.gateway.upstreams[" + i + "]";
      if (server == null) {
        throw new IllegalStateException(path + " must not be null");
      }
      server.validate(path);
      if (!upstreamIds.add(server.getId())) {
        throw new IllegalStateException("Duplicate upstream id: " + server.getId());
      }
      for (String tool : server.getTools()) {
        if (!tool.endsWith("*")) {
          String previous = exactToolOwners.putIfAbsent(tool, server.getId());
          if (previous != null && !previous.equals(server.getId())) {
            throw new IllegalStateException("Tool " + tool + " is declared by both " + previous + " and " + server.getId());
          }
        }
      }
    }
    for (int i = 0; i < rbac.size(); i++) {
      ToolAccessRule rule = rbac.get(i);
      if (rule == null) {
        throw new IllegalStateException("mcp.gateway.rbac[" + i + "] must not be null");
      }
      rule.validate("mcp.gateway.rbac[" + i + "]");
    }
  }

  private static void requirePositive(long value, String property) {
    if (value <= 0) {
      throw new IllegalStateException(property + " must be greater than zero");
    }
  }

  private static void requireText(String value, String property) {
    if (value == null || value.isBlank()) {
      throw new IllegalStateException(property + " must not be blank");
    }
  }

  private static URI requireHttpUri(String value, String property) {
    requireText(value, property);
    URI uri;
    try {
      uri = URI.create(value.trim());
    } catch (IllegalArgumentException e) {
      throw new IllegalStateException(property + " must be a valid URI: " + value, e);
    }
    String scheme = uri.getScheme();
    if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
      throw new IllegalStateException(property + " must use http or https: " + value);
    }
    if (uri.getHost() == null || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null) {
      throw new IllegalStateException(property + " must be an absolute http(s) URI without user info, query, or fragment: " + value);
    }
    return uri;
  }

  /**
   * Validate one exact tool name or trailing-wildcard tool pattern.
   */
  public static void validateToolPattern(String pattern, String property) {
    requireText(pattern, property);
    if (!pattern.equals(pattern.trim()) || pattern.chars().anyMatch(Character::isWhitespace)
        || pattern.chars().anyMatch(Character::isISOControl)) {
      throw new IllegalStateException(property + " must not contain whitespace or control characters: " + pattern);
    }
    int wildcard = pattern.indexOf('*');
    if (wildcard >= 0 && (wildcard != pattern.length() - 1 || pattern.indexOf('*', wildcard + 1) >= 0)) {
      throw new IllegalStateException(property + " must be an exact tool name or a prefix ending in one *: " + pattern);
    }
  }

  private static List<String> normalizeValues(List<String> values, String property) {
    if (values == null) {
      return new ArrayList<>();
    }
    List<String> normalized = new ArrayList<>();
    for (String value : values) {
      requireText(value, property);
      String trimmed = value.trim();
      if (!normalized.contains(trimmed)) {
        normalized.add(trimmed);
      }
    }
    return normalized;
  }

  /**
   * How the gateway speaks to one upstream server.
   */
  public enum ProtocolMode {
    AUTO,
    MODERN,
    LEGACY
  }

  /**
   * One upstream MCP server behind the gateway.
   */
  public static class UpstreamServer {
    private String id;
    private String baseUrl;
    private ProtocolMode protocol = ProtocolMode.AUTO;
    private List<String> tools = new ArrayList<>();
    private Map<String, String> headers = new LinkedHashMap<>();

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
    public ProtocolMode getProtocol() { return protocol; }
    public void setProtocol(ProtocolMode protocol) { this.protocol = protocol == null ? ProtocolMode.AUTO : protocol; }
    public List<String> getTools() { return tools; }
    public void setTools(List<String> tools) { this.tools = tools == null ? new ArrayList<>() : new ArrayList<>(tools); }
    public Map<String, String> getHeaders() { return headers; }
    public void setHeaders(Map<String, String> headers) { this.headers = headers == null ? new LinkedHashMap<>() : new LinkedHashMap<>(headers); }

    void validate(String path) {
      requireText(id, path + ".id");
      if (!UPSTREAM_ID.matcher(id).matches()) {
        throw new IllegalStateException(path + ".id may contain only letters, digits, dot, underscore, and hyphen: " + id);
      }
      requireHttpUri(baseUrl, path + ".base-url");
      if (tools.isEmpty()) {
        throw new IllegalStateException(path + ".tools must declare at least one tool or pattern");
      }
      tools = normalizeValues(tools, path + ".tools");
      for (String tool : tools) {
        validateToolPattern(tool, path + ".tools");
      }
      Map<String, String> normalizedHeaders = new LinkedHashMap<>();
      for (Map.Entry<String, String> header : headers.entrySet()) {
        String name = header.getKey();
        if (name == null || !HEADER_NAME.matcher(name).matches()) {
          throw new IllegalStateException(path + ".headers contains an invalid header name: " + name);
        }
        String lower = name.toLowerCase();
        if (lower.equals("host") || lower.equals("content-length") || lower.equals("mcp-method")
            || lower.equals("mcp-name") || lower.equals("mcp-protocol-version") || lower.equals("mcp-session-id")) {
          throw new IllegalStateException(path + ".headers must not override the gateway-managed header: " + name);
        }
        if (header.getValue() == null || header.getValue().chars().anyMatch(Character::isISOControl)) {
          throw new IllegalStateException(path + ".headers." + name + " must not contain control characters");
        }
        normalizedHeaders.put(name, header.getValue());
      }
      headers = normalizedHeaders;
    }
  }

  /**
   * One per-tool access rule. The tool pattern is an exact name or a prefix ending in {@code *}.
   */
  public static class ToolAccessRule {
    private String tool;
    private List<String> roles = new ArrayList<>();
    private List<String> scopes = new ArrayList<>();

    public String getTool() { return tool; }
    public void setTool(String tool) { this.tool = tool; }
    public List<String> getRoles() { return roles; }
    public void setRoles(List<String> roles) { this.roles = roles == null ? new ArrayList<>() : new ArrayList<>(roles); }
    public List<String> getScopes() { return scopes; }
    public void setScopes(List<String> scopes) { this.scopes = scopes == null ? new ArrayList<>() : new ArrayList<>(scopes); }

    void validate(String path) {
      validateToolPattern(tool, path + ".tool");
      roles = normalizeValues(roles, path + ".roles");
      scopes = normalizeValues(scopes, path + ".scopes");
    }
  }

  /**
   * OAuth 2.1 resource server settings. Disabled by default so the demo runs without an identity provider.
   */
  public static class Security {
    private boolean enabled = false;
    private boolean forwardAuthorization = false;
    private boolean filterToolsListByAccess = true;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public boolean isForwardAuthorization() { return forwardAuthorization; }
    public void setForwardAuthorization(boolean forwardAuthorization) { this.forwardAuthorization = forwardAuthorization; }
    public boolean isFilterToolsListByAccess() { return filterToolsListByAccess; }
    public void setFilterToolsListByAccess(boolean filterToolsListByAccess) { this.filterToolsListByAccess = filterToolsListByAccess; }
  }

  /**
   * Timeouts and fan-out limits for upstream calls.
   */
  public static class Upstream {
    private Duration connectTimeout = Duration.ofSeconds(2);
    private Duration readTimeout = Duration.ofSeconds(30);
    private int maxToolsListPages = 20;
    private int maxTools = 1000;
    private boolean useSystemProxy = false;

    public Duration getConnectTimeout() { return connectTimeout; }
    public void setConnectTimeout(Duration connectTimeout) { this.connectTimeout = connectTimeout; }
    public Duration getReadTimeout() { return readTimeout; }
    public void setReadTimeout(Duration readTimeout) { this.readTimeout = readTimeout; }
    public int getMaxToolsListPages() { return maxToolsListPages; }
    public void setMaxToolsListPages(int maxToolsListPages) { this.maxToolsListPages = maxToolsListPages; }
    public int getMaxTools() { return maxTools; }
    public void setMaxTools(int maxTools) { this.maxTools = maxTools; }
    public boolean isUseSystemProxy() { return useSystemProxy; }
    public void setUseSystemProxy(boolean useSystemProxy) { this.useSystemProxy = useSystemProxy; }

    void validate() {
      if (connectTimeout == null || connectTimeout.isZero() || connectTimeout.isNegative()) {
        throw new IllegalStateException("mcp.gateway.upstream.connect-timeout must be greater than zero");
      }
      if (readTimeout == null || readTimeout.isZero() || readTimeout.isNegative()) {
        throw new IllegalStateException("mcp.gateway.upstream.read-timeout must be greater than zero");
      }
      requirePositive(maxToolsListPages, "mcp.gateway.upstream.max-tools-list-pages");
      requirePositive(maxTools, "mcp.gateway.upstream.max-tools");
    }
  }

  /**
   * Published identity of this gateway in its Server Card.
   */
  public static class ServerCard {
    private String name = "spring-mcp-gateway";
    private String description = "Spring Boot MCP gateway: one Streamable HTTP endpoint federating multiple upstream MCP servers.";
    private String version = "0.1.0";
    private String publicBaseUrl;

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getVersion() { return version; }
    public void setVersion(String version) { this.version = version; }
    public String getPublicBaseUrl() { return publicBaseUrl; }
    public void setPublicBaseUrl(String publicBaseUrl) { this.publicBaseUrl = publicBaseUrl; }

    void validate() {
      requireText(name, "mcp.gateway.server-card.name");
      requireText(description, "mcp.gateway.server-card.description");
      requireText(version, "mcp.gateway.server-card.version");
      if (publicBaseUrl != null && !publicBaseUrl.isBlank()) {
        publicBaseUrl = requireHttpUri(publicBaseUrl, "mcp.gateway.server-card.public-base-url").toString();
        while (publicBaseUrl.endsWith("/")) {
          publicBaseUrl = publicBaseUrl.substring(0, publicBaseUrl.length() - 1);
        }
      } else {
        publicBaseUrl = null;
      }
    }
  }

  /**
   * Audit log settings.
   */
  public static class Audit {
    private boolean enabled = true;
    private boolean logArgumentsHash = true;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public boolean isLogArgumentsHash() { return logArgumentsHash; }
    public void setLogArgumentsHash(boolean logArgumentsHash) { this.logArgumentsHash = logArgumentsHash; }
  }
}
