package io.kroki.server.service;

import io.kroki.server.action.Commander;
import io.kroki.server.error.DiagramException;
import io.kroki.server.format.FileFormat;
import io.vertx.core.Vertx;
import io.vertx.core.json.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class D2ServiceTest {

  private Vertx vertx;
  private Commander commanderMock;
  private D2 d2;

  @BeforeEach
  public void setUp() throws Exception {
    vertx = Vertx.vertx();
    commanderMock = mock(Commander.class);
    when(commanderMock.execute(any(), any(String[].class))).thenReturn("<svg>d2</svg>".getBytes());
    d2 = new D2(vertx, JsonObject.of("KROKI_D2_BIN_PATH", "/path/to/d2"), commanderMock);
  }

  @AfterEach
  public void tearDown() {
    vertx.close();
  }

  @ParameterizedTest
  @ValueSource(strings = {"secure", "safe"})
  public void should_not_read_local_files_or_fetch_urls_unless_unsafe(String safeMode) throws Throwable {
    D2 d2 = new D2(vertx, JsonObject.of("KROKI_D2_BIN_PATH", "/path/to/d2", "KROKI_SAFE_MODE", safeMode), commanderMock);
    d2.convert("a -> b", "d2", FileFormat.SVG, new JsonObject()).await(2, TimeUnit.SECONDS);
    Mockito.verify(commanderMock).execute("a -> b".getBytes(), "/path/to/d2", "--allow-local-files=false", "--bundle=false", "-");
  }

  @Test
  public void should_read_local_files_and_fetch_urls_when_unsafe() throws Throwable {
    D2 d2 = new D2(vertx, JsonObject.of("KROKI_D2_BIN_PATH", "/path/to/d2", "KROKI_SAFE_MODE", "unsafe"), commanderMock);
    d2.convert("a -> b", "d2", FileFormat.SVG, new JsonObject()).await(2, TimeUnit.SECONDS);
    Mockito.verify(commanderMock).execute("a -> b".getBytes(), "/path/to/d2", "-");
  }

  private void convert(JsonObject options) throws Throwable {
    d2.convert("a -> b", "d2", FileFormat.SVG, options).await(2, TimeUnit.SECONDS);
  }

  @Test
  public void should_not_pass_any_diagram_option_by_default() throws Throwable {
    convert(new JsonObject());
    Mockito.verify(commanderMock).execute("a -> b".getBytes(), "/path/to/d2", "--allow-local-files=false", "--bundle=false", "-");
  }

  @ParameterizedTest
  @ValueSource(strings = {"elk", "tala"})
  public void should_pass_an_alternate_layout_engine(String layout) throws Throwable {
    convert(JsonObject.of("layout", layout));
    Mockito.verify(commanderMock).execute("a -> b".getBytes(), "/path/to/d2", "--allow-local-files=false", "--bundle=false", "--layout=" + layout, "-");
  }

  @ParameterizedTest
  @ValueSource(strings = {"dagre", "unknown", ""})
  public void should_not_override_the_layout_engine_of_the_diagram(String layout) throws Throwable {
    // the layout engine set in d2-config (or dagre) is used
    convert(JsonObject.of("layout", layout));
    Mockito.verify(commanderMock).execute("a -> b".getBytes(), "/path/to/d2", "--allow-local-files=false", "--bundle=false", "-");
  }

  @Test
  public void should_map_theme_names_to_ids() throws Throwable {
    convert(JsonObject.of("theme", "Dark Mauve", "dark-theme", "301"));
    Mockito.verify(commanderMock).execute("a -> b".getBytes(), "/path/to/d2", "--allow-local-files=false", "--bundle=false", "--theme=200", "--dark-theme=301", "-");
  }

  @Test
  public void should_fall_back_to_the_default_theme_when_unknown() throws Throwable {
    convert(JsonObject.of("theme", "unknown"));
    Mockito.verify(commanderMock).execute("a -> b".getBytes(), "/path/to/d2", "--allow-local-files=false", "--bundle=false", "--theme=0", "-");
  }

  @Test
  public void should_pass_the_other_options() throws Throwable {
    convert(JsonObject.of("pad", "10", "animate-interval", "1000", "sketch", "", "scale", "2"));
    Mockito.verify(commanderMock).execute("a -> b".getBytes(), "/path/to/d2", "--allow-local-files=false", "--bundle=false", "--pad=10", "--animate-interval=1000", "--sketch", "--scale=2", "-");
  }

  @Test
  public void should_return_the_output_when_the_command_succeeds() {
    byte[] result = D2.COMMAND_STATUS_HANDLER.handle(0, "<svg>d2</svg>".getBytes(), "success: successfully compiled - to - in 2ms\n".getBytes());
    assertThat(result).isEqualTo("<svg>d2</svg>".getBytes());
  }

  @Test
  public void should_report_a_clear_error_when_an_icon_names_a_local_file() {
    String stderr = """
      err: failed to bundle image: imageasset: classify source "./logo.png": localfile: access denied: local-file access is disabled
      err: failed to bundle image: imageasset: classify source "/etc/passwd": localfile: access denied: local-file access is disabled
      err: failed to fully compile (partial render written) -: failed to bundle images: imageasset: classify source "./logo.png": localfile: access denied: local-file access is disabled
      """;
    assertThatThrownBy(() -> D2.COMMAND_STATUS_HANDLER.handle(1, "<svg>partial render</svg>".getBytes(), stderr.getBytes()))
      .isInstanceOf(DiagramException.class)
      .hasMessage("Unable to read \"./logo.png\", \"/etc/passwd\" because local file access is disabled. " +
        "An icon, an image or an import cannot name a local file unless Kroki is running in UNSAFE mode.");
  }

  @Test
  public void should_report_a_clear_error_when_an_import_names_a_local_file() {
    String stderr = "err: failed to compile -: -:1:4: failed to import \"file.d2\": localfile: access denied: local-file access is disabled\n";
    assertThatThrownBy(() -> D2.COMMAND_STATUS_HANDLER.handle(1, new byte[0], stderr.getBytes()))
      .isInstanceOf(DiagramException.class)
      .hasMessage("Unable to read \"file.d2\" because local file access is disabled. " +
        "An icon, an image or an import cannot name a local file unless Kroki is running in UNSAFE mode.");
  }

  @Test
  public void should_not_include_the_partial_render_in_the_error_message() {
    String stderr = """
      err: failed to bundle image: imageasset: load "http://127.0.0.1/db.svg": HTTP request failed
      err: failed to fully compile (partial render written) -: failed to bundle images: imageasset: load "http://127.0.0.1/db.svg": HTTP request failed
      """;
    assertThatThrownBy(() -> D2.COMMAND_STATUS_HANDLER.handle(1, "<svg>partial render</svg>".getBytes(), stderr.getBytes()))
      .isInstanceOf(DiagramException.class)
      .hasMessage(stderr.trim() + " (exit code 1)");
  }

  @Test
  public void should_report_the_syntax_error() {
    String stderr = "err: failed to compile -: -:1:1: connection missing destination\n";
    assertThatThrownBy(() -> D2.COMMAND_STATUS_HANDLER.handle(1, new byte[0], stderr.getBytes()))
      .isInstanceOf(DiagramException.class)
      .hasMessage("err: failed to compile -: -:1:1: connection missing destination (exit code 1)");
  }
}
