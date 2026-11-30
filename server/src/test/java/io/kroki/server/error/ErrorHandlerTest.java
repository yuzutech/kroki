package io.kroki.server.error;

import io.netty.handler.codec.http.DefaultHttpHeaders;
import io.vertx.core.MultiMap;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import io.vertx.core.http.impl.headers.HeadersAdaptor;
import io.vertx.ext.web.RoutingContext;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatcher;
import org.mockito.Mockito;

import java.io.InterruptedIOException;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeoutException;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ErrorHandlerTest {

  @Test
  void should_return_internal_server_error_json() {
    Vertx vertx = Vertx.vertx();
    RoutingContext routingContext = mock(RoutingContext.class);
    HttpServerResponse httpServerResponse = jsonServerResponse();
    HttpServerRequest httpServerRequest = mockHttpServerRequest();

    when(httpServerResponse.getStatusMessage()).thenReturn(null);
    when(routingContext.response()).thenReturn(httpServerResponse);
    when(routingContext.request()).thenReturn(httpServerRequest);
    when(httpServerRequest.method()).thenReturn(HttpMethod.GET);
    ErrorHandler errorHandler = new ErrorHandler(vertx, false);

    errorHandler.handle(routingContext);

    Mockito.verify(httpServerResponse).setStatusMessage("Internal Server Error");
    Mockito.verify(httpServerResponse).setStatusCode(500);
    Mockito.verify(httpServerResponse).end("{\"error\":{\"code\":500,\"type\":\"internal\",\"message\":\"Internal Server Error\"}}");
  }

  @Test
  void should_return_unsupported_format_error_json() {
    Vertx vertx = Vertx.vertx();
    RoutingContext routingContext = mock(RoutingContext.class);
    HttpServerResponse httpServerResponse = jsonServerResponse();
    HttpServerRequest httpServerRequest = mockHttpServerRequest();

    when(httpServerResponse.getStatusMessage()).thenReturn(null);
    when(routingContext.response()).thenReturn(httpServerResponse);
    when(routingContext.request()).thenReturn(httpServerRequest);
    Set<String> supportedDiagrams = new HashSet<>();
    supportedDiagrams.add("svg");
    when(routingContext.failure()).thenReturn(new UnsupportedDiagramTypeException("png", supportedDiagrams));
    when(httpServerRequest.method()).thenReturn(HttpMethod.GET);
    ErrorHandler errorHandler = new ErrorHandler(vertx, false);

    errorHandler.handle(routingContext);

    Mockito.verify(httpServerResponse).setStatusMessage("Bad Request");
    Mockito.verify(httpServerResponse).setStatusCode(400);
    Mockito.verify(httpServerResponse).end("{\"error\":{\"code\":400,\"type\":\"unsupported-diagram-type\",\"message\":\"Unsupported diagram type: png. Must be one of svg\"}}");
  }

  @Test
  void should_return_internal_server_error_json_with_default_status_code() {
    Vertx vertx = Vertx.vertx();
    RoutingContext routingContext = mock(RoutingContext.class);
    HttpServerResponse httpServerResponse = jsonServerResponse();
    HttpServerRequest httpServerRequest = mockHttpServerRequest();

    when(httpServerResponse.getStatusMessage()).thenReturn(null);
    when(routingContext.statusCode()).thenReturn(-1);
    when(routingContext.response()).thenReturn(httpServerResponse);
    when(routingContext.request()).thenReturn(httpServerRequest);
    when(httpServerRequest.method()).thenReturn(HttpMethod.GET);
    ErrorHandler errorHandler = new ErrorHandler(vertx, false);

    errorHandler.handle(routingContext);

    Mockito.verify(httpServerResponse).setStatusMessage("Internal Server Error");
    Mockito.verify(httpServerResponse).setStatusCode(500);
    Mockito.verify(httpServerResponse).end("{\"error\":{\"code\":500,\"type\":\"internal\",\"message\":\"Internal Server Error\"}}");
  }

  @Test
  void should_return_service_unavailable_error_json() {
    Vertx vertx = Vertx.vertx();
    RoutingContext routingContext = mock(RoutingContext.class);
    HttpServerResponse httpServerResponse = jsonServerResponse();
    HttpServerRequest httpServerRequest = mockHttpServerRequest();

    when(httpServerResponse.getStatusMessage()).thenReturn(null);
    when(routingContext.statusCode()).thenReturn(-1);
    when(routingContext.response()).thenReturn(httpServerResponse);
    when(routingContext.request()).thenReturn(httpServerRequest);
    when(routingContext.failure()).thenReturn(new ServiceUnavailableException("Mermaid service is unavailable!"));
    when(httpServerRequest.method()).thenReturn(HttpMethod.GET);
    ErrorHandler errorHandler = new ErrorHandler(vertx, false);

    errorHandler.handle(routingContext);

    Mockito.verify(httpServerResponse).setStatusMessage("Service Unavailable");
    Mockito.verify(httpServerResponse).setStatusCode(503);
    Mockito.verify(httpServerResponse).end("{\"error\":{\"code\":503,\"type\":\"service-unavailable\",\"message\":\"Mermaid service is unavailable!\"}}");
  }

  @Test
  void should_return_diagram_error_json_with_location() {
    HttpServerResponse httpServerResponse = handleJson(DiagramException.withLine("Syntax Error?", 2));

    Mockito.verify(httpServerResponse).setStatusCode(400);
    Mockito.verify(httpServerResponse).end("{\"error\":{\"code\":400,\"type\":\"diagram-error\",\"message\":\"Syntax Error?\",\"line\":2}}");
  }

  @Test
  void should_return_diagram_error_json_with_line_and_column() {
    HttpServerResponse httpServerResponse = handleJson(new DiagramException("Parse error on line 3, column 5: unexpected token", "Parse error on line 3, column 5: unexpected token", 3, 5, 400, null));

    Mockito.verify(httpServerResponse).setStatusCode(400);
    Mockito.verify(httpServerResponse).end("{\"error\":{\"code\":400,\"type\":\"diagram-error\",\"message\":\"Parse error on line 3, column 5: unexpected token\",\"line\":3,\"column\":5}}");
  }

  @Test
  void should_return_diagram_error_json_without_location() {
    HttpServerResponse httpServerResponse = handleJson(new DiagramException("Error: syntax error in line 1 near 'x' (exit code 1)"));

    Mockito.verify(httpServerResponse).setStatusCode(400);
    Mockito.verify(httpServerResponse).end("{\"error\":{\"code\":400,\"type\":\"diagram-error\",\"message\":\"Error: syntax error in line 1 near 'x' (exit code 1)\"}}");
  }

  @Test
  void should_return_companion_error_json() {
    HttpServerResponse httpServerResponse = handleJson(new CompanionException("ProtocolError: Unable to capture screenshot", 500, ErrorType.INTERNAL));

    Mockito.verify(httpServerResponse).setStatusMessage("Internal Server Error");
    Mockito.verify(httpServerResponse).setStatusCode(500);
    Mockito.verify(httpServerResponse).end("{\"error\":{\"code\":500,\"type\":\"internal\",\"message\":\"ProtocolError: Unable to capture screenshot\"}}");
  }

  @Test
  void should_return_decode_error_json() {
    HttpServerResponse httpServerResponse = handleJson(new BadRequestException("Unable to decode the source.", new DecodeException("Unable to decode the source."), ErrorType.DECODE));

    Mockito.verify(httpServerResponse).setStatusCode(400);
    Mockito.verify(httpServerResponse).end("{\"error\":{\"code\":400,\"type\":\"decode\",\"message\":\"Unable to decode the source.\"}}");
  }

  @Test
  void should_return_invalid_request_error_json() {
    HttpServerResponse httpServerResponse = handleJson(new BadRequestException("Request body must not be empty."));

    Mockito.verify(httpServerResponse).setStatusCode(400);
    Mockito.verify(httpServerResponse).end("{\"error\":{\"code\":400,\"type\":\"invalid-request\",\"message\":\"Request body must not be empty.\"}}");
  }

  @Test
  void should_return_timeout_error_json_when_a_command_is_killed() {
    HttpServerResponse httpServerResponse = handleJson(new InterruptedIOException("Process was forcibly killed (not responding after 5s seconds)"));

    Mockito.verify(httpServerResponse).setStatusMessage("Gateway Timeout");
    Mockito.verify(httpServerResponse).setStatusCode(504);
    Mockito.verify(httpServerResponse).end("{\"error\":{\"code\":504,\"type\":\"timeout\",\"message\":\"The diagram conversion timed out. The diagram may be too large or too complex, or the server is busy: simplify the diagram or retry later.\"}}");
  }

  @Test
  void should_return_timeout_error_json_when_a_companion_does_not_respond() {
    // the message of the exception names the internal host of the companion, it must not be sent to the client
    HttpServerResponse httpServerResponse = handleJson(new TimeoutException("The timeout period of 30000ms has been exceeded while executing POST /mermaid/png for server mermaid:8002"));

    Mockito.verify(httpServerResponse).setStatusCode(504);
    Mockito.verify(httpServerResponse).end("{\"error\":{\"code\":504,\"type\":\"timeout\",\"message\":\"The diagram conversion timed out. The diagram may be too large or too complex, or the server is busy: simplify the diagram or retry later.\"}}");
  }

  @Test
  void should_return_the_status_message_when_a_request_is_rejected_without_a_cause() {
    Vertx vertx = Vertx.vertx();
    RoutingContext routingContext = mock(RoutingContext.class);
    HttpServerResponse httpServerResponse = jsonServerResponse();
    HttpServerRequest httpServerRequest = mockHttpServerRequest();

    when(routingContext.statusCode()).thenReturn(417);
    when(routingContext.response()).thenReturn(httpServerResponse);
    when(routingContext.request()).thenReturn(httpServerRequest);
    when(httpServerRequest.method()).thenReturn(HttpMethod.POST);
    new ErrorHandler(vertx, true).handle(routingContext);

    Mockito.verify(httpServerResponse).setStatusMessage("Expectation Failed");
    Mockito.verify(httpServerResponse).setStatusCode(417);
    Mockito.verify(httpServerResponse).end("{\"error\":{\"code\":417,\"type\":\"invalid-request\",\"message\":\"Expectation Failed\"}}");
  }

  @Test
  void should_keep_the_location_in_the_text_error_message() {
    Vertx vertx = Vertx.vertx();
    RoutingContext routingContext = mock(RoutingContext.class);
    HttpServerResponse httpServerResponse = plainResponse();
    HttpServerRequest httpServerRequest = mock(HttpServerRequest.class);

    when(httpServerRequest.getHeader(HttpHeaders.ACCEPT)).thenReturn("text/plain");
    when(routingContext.response()).thenReturn(httpServerResponse);
    when(routingContext.request()).thenReturn(httpServerRequest);
    when(routingContext.failure()).thenReturn(DiagramException.withLine("Syntax Error?", 2));
    when(httpServerRequest.method()).thenReturn(HttpMethod.GET);
    new ErrorHandler(vertx, false).handle(routingContext);

    Mockito.verify(httpServerResponse).end("Error 400: Syntax Error? (line: 2)");
  }

  private HttpServerResponse handleJson(Throwable failure) {
    Vertx vertx = Vertx.vertx();
    RoutingContext routingContext = mock(RoutingContext.class);
    HttpServerResponse httpServerResponse = jsonServerResponse();
    HttpServerRequest httpServerRequest = mockHttpServerRequest();

    when(routingContext.statusCode()).thenReturn(-1);
    when(routingContext.response()).thenReturn(httpServerResponse);
    when(routingContext.request()).thenReturn(httpServerRequest);
    when(routingContext.failure()).thenReturn(failure);
    when(httpServerRequest.method()).thenReturn(HttpMethod.GET);
    new ErrorHandler(vertx, false).handle(routingContext);
    return httpServerResponse;
  }

  @Test
  void should_return_svg_error_image() {
    Vertx vertx = Vertx.vertx();
    RoutingContext routingContext = mock(RoutingContext.class);
    HttpServerResponse httpServerResponse = plainResponse();
    HttpServerRequest httpServerRequest = mock(HttpServerRequest.class);

    when(httpServerResponse.getStatusMessage()).thenReturn(null);
    when(httpServerRequest.getHeader(HttpHeaders.ACCEPT)).thenReturn("image/svg+xml");
    when(routingContext.response()).thenReturn(httpServerResponse);
    when(routingContext.request()).thenReturn(httpServerRequest);
    when(routingContext.failure()).thenReturn(new BadRequestException("Syntax Error? (line: 1)"));
    when(httpServerRequest.method()).thenReturn(HttpMethod.GET);
    ErrorHandler errorHandler = new ErrorHandler(vertx, false);

    errorHandler.handle(routingContext);

    Mockito.verify(httpServerResponse).setStatusMessage("Bad Request");
    Mockito.verify(httpServerResponse).setStatusCode(400);
    Mockito.verify(httpServerResponse).end(argThat((ArgumentMatcher<String>) argument ->
      argument.contains("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\"?>\n") &&
        argument.contains("<tspan x=\"10\" dy=\"16\">Error 400: Syntax Error? (line: 1)</tspan>\n")
    ));
  }

  @Test
  void should_return_svg_error_image_when_accept_contains_image_svg_xml() {
    Vertx vertx = Vertx.vertx();
    RoutingContext routingContext = mock(RoutingContext.class);
    HttpServerResponse httpServerResponse = plainResponse();
    HttpServerRequest httpServerRequest = mock(HttpServerRequest.class);

    when(httpServerResponse.getStatusMessage()).thenReturn(null);
    when(httpServerRequest.getHeader(HttpHeaders.ACCEPT)).thenReturn("image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8");
    when(routingContext.response()).thenReturn(httpServerResponse);
    when(routingContext.request()).thenReturn(httpServerRequest);
    when(routingContext.failure()).thenReturn(new BadRequestException("Syntax Error? (line: 1)"));
    when(httpServerRequest.method()).thenReturn(HttpMethod.GET);
    ErrorHandler errorHandler = new ErrorHandler(vertx, false);

    errorHandler.handle(routingContext);

    Mockito.verify(httpServerResponse).setStatusMessage("Bad Request");
    Mockito.verify(httpServerResponse).setStatusCode(400);
    Mockito.verify(httpServerResponse).end(argThat((ArgumentMatcher<String>) argument ->
      argument.contains("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\"?>\n") &&
        argument.contains("<tspan x=\"10\" dy=\"16\">Error 400: Syntax Error? (line: 1)</tspan>\n")
    ));
  }

  private HttpServerResponse plainResponse() {
    HttpServerResponse httpServerResponse = mock(HttpServerResponse.class);
    MultiMap headers = new HeadersAdaptor(new DefaultHttpHeaders());
    when(httpServerResponse.headers()).thenReturn(headers);
    return httpServerResponse;
  }

  private HttpServerResponse jsonServerResponse() {
    HttpServerResponse httpServerResponse = mock(HttpServerResponse.class);
    MultiMap headers = new HeadersAdaptor(new DefaultHttpHeaders());
    headers.add(HttpHeaders.CONTENT_TYPE, "application/json");
    when(httpServerResponse.headers()).thenReturn(headers);
    return httpServerResponse;
  }

  private HttpServerRequest mockHttpServerRequest() {
    HttpServerRequest httpServerRequest = mock(HttpServerRequest.class);
    MultiMap headers = new HeadersAdaptor(new DefaultHttpHeaders());
    headers.add(HttpHeaders.ACCEPT, "application/json");
    when(httpServerRequest.headers()).thenReturn(headers);
    return httpServerRequest;
  }
}
