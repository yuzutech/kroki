package io.kroki.server.service;

import io.kroki.server.action.Commander;
import io.kroki.server.format.FileFormat;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.json.JsonObject;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class PredictygraphServiceTest {

  private static final String SOURCE = "api -> db \"read\"";

  private static Commander commanderMock() throws Exception {
    Commander commanderMock = mock(Commander.class);
    when(commanderMock.execute(any(), any(String[].class))).thenReturn("<svg>predictygraph</svg>".getBytes());
    return commanderMock;
  }

  private static Predictygraph newPredictygraph(Vertx vertx, Commander commander) {
    return new Predictygraph(vertx, new JsonObject().put("KROKI_PREDICTYGRAPH_BIN_PATH", "/path/to/predictygraph"), commander);
  }

  @Test
  public void should_read_from_stdin_without_options() throws Throwable {
    Vertx vertx = Vertx.vertx();
    Commander commanderMock = commanderMock();
    Buffer buffer = newPredictygraph(vertx, commanderMock).convert(SOURCE, "predictygraph", FileFormat.SVG, new JsonObject()).await(2, TimeUnit.SECONDS);
    assertThat(buffer.toString()).isEqualTo("<svg>predictygraph</svg>");
    Mockito.verify(commanderMock).execute(SOURCE.getBytes(), "/path/to/predictygraph");
  }

  @Test
  public void should_pass_theme_dark_theme_and_animate_options() throws Throwable {
    Vertx vertx = Vertx.vertx();
    Commander commanderMock = commanderMock();
    JsonObject options = new JsonObject().put("theme", "github-light").put("dark-theme", "nord").put("animate", "");
    newPredictygraph(vertx, commanderMock).convert(SOURCE, "predictygraph", FileFormat.SVG, options).await(2, TimeUnit.SECONDS);
    Mockito.verify(commanderMock).execute(SOURCE.getBytes(), "/path/to/predictygraph", "--theme=github-light", "--dark-theme=nord", "--animate");
  }

  @Test
  public void should_keep_a_theme_starting_with_a_dash_in_one_argument() throws Throwable {
    Vertx vertx = Vertx.vertx();
    Commander commanderMock = commanderMock();
    JsonObject options = new JsonObject().put("theme", "--animate");
    newPredictygraph(vertx, commanderMock).convert(SOURCE, "predictygraph", FileFormat.SVG, options).await(2, TimeUnit.SECONDS);
    Mockito.verify(commanderMock).execute(SOURCE.getBytes(), "/path/to/predictygraph", "--theme=--animate");
  }
}
