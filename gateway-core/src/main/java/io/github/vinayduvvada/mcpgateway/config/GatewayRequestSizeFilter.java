package io.github.vinayduvvada.mcpgateway.config;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Rejects oversized MCP requests before the controller buffers the body. The content
 * length check handles declared bodies, and the capped stream handles chunked bodies.
 */
public class GatewayRequestSizeFilter extends OncePerRequestFilter {

  private final GatewayProperties properties;

  public GatewayRequestSizeFilter(GatewayProperties properties) {
    this.properties = properties;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return !"POST".equalsIgnoreCase(request.getMethod()) || !"/mcp".equals(request.getServletPath());
  }

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    int limit = properties.getMaxRequestBytes();
    if (request.getContentLengthLong() > limit) {
      writeTooLarge(response, limit);
      return;
    }
    try {
      chain.doFilter(new CappedRequest(request, limit), response);
    } catch (RequestTooLargeException e) {
      if (!response.isCommitted()) {
        response.reset();
        writeTooLarge(response, limit);
      }
    }
  }

  private void writeTooLarge(HttpServletResponse response, int limit) throws IOException {
    response.setStatus(HttpStatus.PAYLOAD_TOO_LARGE.value());
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    String body = "{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32600,\"message\":\"Request body exceeds "
        + limit + " bytes\"}}";
    response.getOutputStream().write(body.getBytes(StandardCharsets.UTF_8));
  }

  /**
   * Raised when a chunked request body crosses the configured limit while being read.
   */
  public static class RequestTooLargeException extends IOException {
    public RequestTooLargeException(int limit) {
      super("Request body exceeds " + limit + " bytes");
    }
  }

  private static class CappedRequest extends HttpServletRequestWrapper {

    private final int limit;
    private ServletInputStream stream;
    private BufferedReader reader;

    CappedRequest(HttpServletRequest request, int limit) {
      super(request);
      this.limit = limit;
    }

    @Override
    public ServletInputStream getInputStream() throws IOException {
      if (stream == null) {
        byte[] body = super.getInputStream().readNBytes(limit + 1);
        if (body.length > limit) {
          throw new RequestTooLargeException(limit);
        }
        stream = new ServletInputStream() {
          private final ByteArrayInputStream delegate = new ByteArrayInputStream(body);

          @Override
          public int read() {
            return delegate.read();
          }

          @Override
          public int read(byte[] bytes, int offset, int length) {
            return delegate.read(bytes, offset, length);
          }

          @Override
          public boolean isFinished() {
            return delegate.available() == 0;
          }

          @Override
          public boolean isReady() {
            return true;
          }

          @Override
          public void setReadListener(ReadListener readListener) {
            throw new UnsupportedOperationException("Async reads are not supported for MCP requests");
          }
        };
      }
      return stream;
    }

    @Override
    public BufferedReader getReader() throws IOException {
      if (reader == null) {
        String encoding = getCharacterEncoding();
        reader = new BufferedReader(new InputStreamReader(getInputStream(),
            encoding == null ? StandardCharsets.UTF_8 : java.nio.charset.Charset.forName(encoding)));
      }
      return reader;
    }
  }
}
