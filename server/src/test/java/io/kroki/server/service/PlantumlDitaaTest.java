package io.kroki.server.service;

import io.kroki.server.format.FileFormat;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.json.JsonObject;
import io.vertx.junit5.VertxExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A PlantUML diagram that contains a Ditaa diagram is converted by Ditaa, the result must be the output of Ditaa.
 */
@ExtendWith(VertxExtension.class)
@EnabledOnOs({OS.LINUX, OS.MAC})
class PlantumlDitaaTest {

  private static final String DITAA = "+----+\n| hi |\n+----+";

  private Plantuml plantuml;

  @BeforeEach
  void create_service(Vertx vertx, @TempDir Path tempDir) throws IOException {
    // a Ditaa binary that returns the diagram source as is, to assert what is sent to Ditaa and what is returned to the client
    Path echo = Files.writeString(tempDir.resolve("echo"), "#!/bin/sh\ncat\n");
    Files.setPosixFilePermissions(echo, PosixFilePermissions.fromString("rwx------"));
    plantuml = new Plantuml(vertx, new JsonObject().put("KROKI_DITAA_BIN_PATH", echo.toString()));
  }

  @Test
  void should_return_the_output_of_ditaa_for_the_ditaa_keyword() throws TimeoutException {
    Buffer result = plantuml.convert("@startuml\nditaa\n" + DITAA + "\n@enduml", "plantuml", FileFormat.SVG, new JsonObject()).await(5, TimeUnit.SECONDS);

    assertThat(result.toString()).contains(DITAA);
  }

  @Test
  void should_return_the_output_of_ditaa_for_startditaa() throws TimeoutException {
    Buffer result = plantuml.convert("@startditaa\n" + DITAA + "\n@endditaa", "plantuml", FileFormat.SVG, new JsonObject()).await(5, TimeUnit.SECONDS);

    assertThat(result.toString()).contains(DITAA);
  }
}
