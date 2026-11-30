package io.kroki.server;

import io.vertx.core.DeploymentOptions;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.client.HttpResponse;
import io.vertx.ext.web.client.WebClient;
import io.vertx.ext.web.codec.BodyCodec;
import io.vertx.junit5.VertxExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Errors raised by the gateway itself (before a diagram library is involved) must tell the client what is wrong.
 */
@ExtendWith(VertxExtension.class)
class ServerErrorTest {

  private static final String DIAGRAM = "digraph G {\n  Hello -> World\n}\n";

  private int port;

  @BeforeEach
  void deploy_verticle(Vertx vertx, @TempDir Path tempDir) throws IOException, TimeoutException {
    ServerSocket socket = new ServerSocket(0);
    port = socket.getLocalPort();
    socket.close();
    // a diagram library that returns the diagram source as is, to assert what the gateway sends to the diagram library
    Path echo = Files.writeString(tempDir.resolve("echo"), "#!/bin/sh\ncat\n");
    Files.setPosixFilePermissions(echo, PosixFilePermissions.fromString("rwx------"));
    JsonObject config = new JsonObject()
      .put("KROKI_PORT", port)
      .put("KROKI_BODY_LIMIT", 20000)
      .put("KROKI_DOT_BIN_PATH", echo.toString());
    vertx.deployVerticle(new Server(), new DeploymentOptions().setConfig(config)).await(5, TimeUnit.SECONDS);
  }

  @Test
  void should_convert_a_long_diagram_sent_as_form_urlencoded(Vertx vertx) throws TimeoutException {
    // curl -d sends "Content-Type: application/x-www-form-urlencoded", a form field is limited to 8192 bytes
    String source = DIAGRAM + ("// " + "a".repeat(96) + "\n").repeat(100);
    HttpResponse<String> response = post(vertx, "/graphviz/svg", "application/x-www-form-urlencoded", source);

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    assertThat(response.body()).isEqualTo(source);
  }

  @Test
  void should_convert_a_diagram_sent_as_form_urlencoded_that_is_not_a_valid_form(Vertx vertx) throws TimeoutException {
    // a percent sign that does not start an escape sequence is not a valid form (Mermaid comments start with %%)
    String source = DIAGRAM + "// 100%% & a=b=c %zz + d\n";
    HttpResponse<String> response = post(vertx, "/graphviz/svg", "application/x-www-form-urlencoded; charset=UTF-8", source);

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    assertThat(response.body()).isEqualTo(source);
  }

  @Test
  void should_explain_that_a_multipart_form_is_not_supported(Vertx vertx) throws TimeoutException {
    HttpResponse<String> response = post(vertx, "/graphviz/svg", "multipart/form-data; boundary=x", "--x\r\nnot a part\r\n--x--\r\n");

    assertThat(response.statusCode()).isEqualTo(400);
    JsonObject error = new JsonObject(response.body()).getJsonObject("error");
    assertThat(error.getString("type")).isEqualTo("invalid-request");
    assertThat(error.getString("message")).contains("multipart/form-data", "text/plain", "application/json");
  }

  @Test
  void should_explain_that_the_json_body_is_invalid(Vertx vertx) throws TimeoutException {
    HttpResponse<String> response = post(vertx, "/", "application/json", "@startuml\nBob -> Alice\n@enduml");

    assertThat(response.statusCode()).isEqualTo(400);
    JsonObject error = new JsonObject(response.body()).getJsonObject("error");
    assertThat(error.getString("type")).isEqualTo("invalid-request");
    assertThat(error.getString("message")).isEqualTo("The request body is not a valid JSON object: Unexpected character ('@' (code 64)): expected a valid value (JSON String, Number, Array, Object or token 'null', 'true' or 'false') (line: 1, column: 1)");
  }

  @Test
  void should_explain_that_the_json_body_of_a_diagram_request_is_invalid(Vertx vertx) throws TimeoutException {
    HttpResponse<String> response = post(vertx, "/graphviz/svg", "application/json", "{\"diagram_source\": \"digraph {}\",}");

    assertThat(response.statusCode()).isEqualTo(400);
    JsonObject error = new JsonObject(response.body()).getJsonObject("error");
    assertThat(error.getString("type")).isEqualTo("invalid-request");
    assertThat(error.getString("message")).startsWith("The request body is not a valid JSON object");
  }

  @Test
  void should_explain_that_a_json_field_has_the_wrong_type(Vertx vertx) throws TimeoutException {
    HttpResponse<String> response = post(vertx, "/", "application/json", "{\"diagram_source\": \"digraph {}\", \"diagram_type\": \"graphviz\", \"output_format\": \"svg\", \"diagram_options\": \"theme=dark\"}");

    assertThat(response.statusCode()).isEqualTo(400);
    JsonObject error = new JsonObject(response.body()).getJsonObject("error");
    assertThat(error.getString("type")).isEqualTo("invalid-request");
    assertThat(error.getString("message")).isEqualTo("Field diagram_options must be a JSON object.");
  }

  @Test
  void should_explain_that_the_body_is_too_large(Vertx vertx) throws TimeoutException {
    HttpResponse<String> response = post(vertx, "/graphviz/svg", "text/plain", "a".repeat(20001));

    assertThat(response.statusCode()).isEqualTo(413);
    JsonObject error = new JsonObject(response.body()).getJsonObject("error");
    assertThat(error.getString("type")).isEqualTo("invalid-request");
    assertThat(error.getString("message")).contains("20000 bytes", "KROKI_BODY_LIMIT");
  }

  @Test
  void should_explain_that_the_origin_is_rejected(Vertx vertx) throws TimeoutException {
    HttpResponse<String> response = WebClient.create(vertx).get(port, "localhost", "/")
      .putHeader("Origin", "not an origin")
      .putHeader("Accept", "application/json")
      .as(BodyCodec.string())
      .send()
      .await(5, TimeUnit.SECONDS);

    assertThat(response.statusCode()).isEqualTo(403);
    assertThat(response.statusMessage()).isEqualTo("Forbidden");
    JsonObject error = new JsonObject(response.body()).getJsonObject("error");
    assertThat(error.getString("type")).isEqualTo("invalid-request");
    assertThat(error.getString("message")).contains("Origin");
  }

  private HttpResponse<String> post(Vertx vertx, String uri, String contentType, String body) throws TimeoutException {
    return WebClient.create(vertx).post(port, "localhost", uri)
      .putHeader("Content-Type", contentType)
      .putHeader("Accept", "application/json")
      .as(BodyCodec.string())
      .sendBuffer(Buffer.buffer(body))
      .await(10, TimeUnit.SECONDS);
  }
}
