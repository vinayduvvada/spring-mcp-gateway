package io.github.vinayduvvada.mcpgateway.federation;

/**
 * One request to forward to an upstream MCP server.
 */
public record UpstreamRequest(String method, String toolName, byte[] body, String authorization,
    String protocolVersion) {
}
