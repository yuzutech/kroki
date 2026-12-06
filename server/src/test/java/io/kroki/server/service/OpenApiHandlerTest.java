package io.kroki.server.service;

import io.vertx.core.Vertx;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.handler.BodyHandler;
import io.vertx.junit5.VertxExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(VertxExtension.class)
class OpenApiHandlerTest {

  @Test
  void should_not_document_a_diagram_service_without_renderer_formats(Vertx vertx) {
    DiagramService service = mock(DiagramService.class);
    when(service.getSupportedFormats()).thenReturn(List.of());
    when(service.getOptions()).thenReturn(List.of());
    when(service.getVersion()).thenReturn("1.0");
    DiagramRegistry registry = new DiagramRegistry(Router.router(vertx), BodyHandler.create(false));
    registry.register(service, "empty");

    JsonObject paths = new OpenApiHandler(registry, "test").build().getJsonObject("paths");
    JsonArray diagramTypes = paths.getJsonObject("/").getJsonObject("post")
      .getJsonObject("requestBody").getJsonObject("content").getJsonObject("application/json")
      .getJsonObject("schema").getJsonObject("properties").getJsonObject("diagram_type").getJsonArray("enum");

    assertThat(paths.fieldNames()).noneMatch(path -> path.startsWith("/empty"));
    assertThat(diagramTypes).doesNotContain("empty");
  }
}
