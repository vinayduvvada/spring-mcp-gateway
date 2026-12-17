package io.github.vinayduvvada.mcpgateway.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import jakarta.servlet.http.HttpServletRequest;

class GatewayRequestSizeFilterTest {

  private static MockHttpServletRequest request(byte[] body, long contentLength) {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp") {
      @Override
      public long getContentLengthLong() {
        return contentLength;
      }
    };
    request.setServletPath("/mcp");
    request.setContent(body);
    return request;
  }

  @Test
  void declaredOversizedBodyIs413() throws Exception {
    GatewayProperties properties = new GatewayProperties();
    properties.setMaxRequestBytes(4);
    GatewayRequestSizeFilter filter = new GatewayRequestSizeFilter(properties);
    MockHttpServletResponse response = new MockHttpServletResponse();
    MockFilterChain chain = new MockFilterChain();

    filter.doFilter(request("0123456789".getBytes(StandardCharsets.UTF_8), 10), response, chain);

    assertThat(response.getStatus()).isEqualTo(413);
    assertThat(response.getContentAsString()).contains("Request body exceeds 4 bytes");
    assertThat(chain.getRequest()).isNull();
  }

  @Test
  void chunkedOversizedBodyIs413WhenRead() throws Exception {
    GatewayProperties properties = new GatewayProperties();
    properties.setMaxRequestBytes(4);
    GatewayRequestSizeFilter filter = new GatewayRequestSizeFilter(properties);
    MockHttpServletResponse response = new MockHttpServletResponse();

    filter.doFilter(request("0123456789".getBytes(StandardCharsets.UTF_8), -1), response,
        (servletRequest, servletResponse) -> ((HttpServletRequest) servletRequest).getInputStream().readAllBytes());

    assertThat(response.getStatus()).isEqualTo(413);
    assertThat(response.getContentAsString()).contains("Request body exceeds 4 bytes");
  }

  @Test
  void bodyWithinLimitReachesChain() throws Exception {
    GatewayProperties properties = new GatewayProperties();
    properties.setMaxRequestBytes(16);
    GatewayRequestSizeFilter filter = new GatewayRequestSizeFilter(properties);
    MockHttpServletResponse response = new MockHttpServletResponse();
    AtomicReference<String> seen = new AtomicReference<>();

    filter.doFilter(request("{}".getBytes(StandardCharsets.UTF_8), 2), response,
        (servletRequest, servletResponse) -> seen.set(new String(
            ((HttpServletRequest) servletRequest).getInputStream().readAllBytes(), StandardCharsets.UTF_8)));

    assertThat(response.getStatus()).isEqualTo(200);
    assertThat(seen.get()).isEqualTo("{}");
  }
}
