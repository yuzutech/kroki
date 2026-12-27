package io.kroki.server.service;

import io.kroki.server.error.UnsupportedFormatException;
import io.kroki.server.format.FileFormat;
import io.vertx.core.Future;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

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

  private static final String DITAA = "+----+\n| hi |\n+----+\n";

  private Plantuml plantuml;
  private Path called;

  @BeforeEach
  void create_service(Vertx vertx, @TempDir Path tempDir) throws IOException {
    called = tempDir.resolve("called");
    // a Ditaa binary that returns its arguments followed by the diagram source,
    // to assert what is sent to Ditaa and what is returned to the client
    Path ditaa = Files.writeString(tempDir.resolve("ditaa"), "#!/bin/sh\ntouch '" + called + "'\necho \"args: $*\"\ncat\n");
    Files.setPosixFilePermissions(ditaa, PosixFilePermissions.fromString("rwx------"));
    plantuml = new Plantuml(vertx, new JsonObject().put("KROKI_DITAA_BIN_PATH", ditaa.toString()));
  }

  @Test
  void should_return_the_output_of_ditaa_for_the_ditaa_keyword() throws TimeoutException {
    Buffer result = convert("@startuml\nditaa\n" + DITAA + "@enduml", FileFormat.SVG).await(5, TimeUnit.SECONDS);

    assertThat(result.toString()).isEqualTo("args: --svg -\n" + DITAA);
  }

  @Test
  void should_return_the_output_of_ditaa_for_startditaa() throws TimeoutException {
    Buffer result = convert("@startditaa\n" + DITAA + "@endditaa", FileFormat.SVG).await(5, TimeUnit.SECONDS);

    assertThat(result.toString()).isEqualTo("args: --svg -\n" + DITAA);
  }

  @ParameterizedTest
  @ValueSource(strings = {
    "@startditaa -E -S scale=2 \n" + DITAA + "@endditaa",
    "@startditaa < --no-separation, --no-shadows, scale=2\n" + DITAA + "@endditaa",
    "@startuml\nditaa(-E, --no-shadows, scale=2)\n" + DITAA + "@enduml",
  })
  void should_pass_the_options_of_the_diagram_to_ditaa(String source) throws TimeoutException {
    Buffer result = convert(source, FileFormat.SVG).await(5, TimeUnit.SECONDS);

    assertThat(result.toString()).isEqualTo("args: --svg --no-separation --scale 2 --no-shadows -\n" + DITAA);
  }

  @Test
  void should_prefer_the_options_of_the_request() throws TimeoutException {
    JsonObject options = new JsonObject().put("scale", "3").put("round-corners", "");
    Buffer result = plantuml.convert("@startditaa -E scale=2\n" + DITAA + "@endditaa", "plantuml", FileFormat.SVG, options)
      .await(5, TimeUnit.SECONDS);

    assertThat(result.toString()).isEqualTo("args: --svg --no-separation --round-corners --scale 3 -\n" + DITAA);
  }

  @Test
  void should_return_a_png_image_from_ditaa() throws TimeoutException {
    Buffer result = convert("@startditaa\n" + DITAA + "@endditaa", FileFormat.PNG).await(5, TimeUnit.SECONDS);

    // PNG is the default output format of Ditaa
    assertThat(result.toString()).isEqualTo("args: -\n" + DITAA);
  }

  @ParameterizedTest
  @EnumSource(value = FileFormat.class, names = {"PDF", "BASE64", "TXT", "UTXT"})
  void should_reject_a_format_that_ditaa_does_not_support(FileFormat fileFormat) {
    // PlantUML supports these formats but Ditaa would return a PNG image
    Future<Buffer> result = convert("@startditaa\n" + DITAA + "@endditaa", fileFormat);

    assertThat(result.failed()).isTrue();
    assertThat(result.cause())
      .isInstanceOf(UnsupportedFormatException.class)
      .hasMessage("Unsupported output format: " + fileFormat.getName() + " for ditaa. Must be one of svg or png.");
    assertThat(called).doesNotExist();
  }

  private Future<Buffer> convert(String source, FileFormat fileFormat) {
    return plantuml.convert(source, "plantuml", fileFormat, new JsonObject());
  }
}
