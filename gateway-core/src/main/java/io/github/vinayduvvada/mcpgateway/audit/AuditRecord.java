package io.github.vinayduvvada.mcpgateway.audit;

import java.time.Instant;

/**
 * One structured audit record per MCP tool call. Argument values are never stored,
 * only a hash of the raw request body when hashing is enabled.
 */
public record AuditRecord(
    Instant timestamp,
    String requestId,
    String caller,
    String method,
    String tool,
    String upstreamId,
    String decision,
    int statusCode,
    long latencyMs,
    String argumentsHash,
    String error) {
}
