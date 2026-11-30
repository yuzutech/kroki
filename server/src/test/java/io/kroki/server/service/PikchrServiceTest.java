package io.kroki.server.service;

import io.kroki.server.action.Commander;
import io.kroki.server.error.DiagramException;
import io.kroki.server.format.FileFormat;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.json.JsonObject;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.HashMap;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class PikchrServiceTest {

  @Test
  public void should_call_pikchr_with_correct_arguments() throws Throwable {
    Vertx vertx = Vertx.vertx();
    Commander commanderMock = mock(Commander.class);
    when(commanderMock.execute(any(), any(String[].class))).thenReturn("<svg>pikchr</svg>".getBytes());
    HashMap<String, Object> config = new HashMap<>();
    config.put("KROKI_SAFE_MODE", "unsafe");
    config.put("KROKI_PIKCHR_BIN_PATH", "/path/to/pikchr");
    Pikchr pikchrService = new Pikchr(vertx, new JsonObject(config), commanderMock);
    Buffer buffer = pikchrService.convert("{}", "pikchr", FileFormat.SVG, new JsonObject()).await(2, TimeUnit.SECONDS);
    assertThat(buffer.toString()).isEqualTo("<svg>pikchr</svg>");
    Mockito.verify(commanderMock).execute("{}".getBytes(), "/path/to/pikchr", "--svg-only", "-");
  }

  // the outputs below were captured from the pikchr binary shipped with Kroki (85e65b9686)

  @Test
  public void should_return_the_output_when_the_command_succeeds() {
    byte[] result = Pikchr.COMMAND_STATUS_HANDLER.handle(0, "<svg>pikchr</svg>".getBytes(), new byte[0]);
    assertThat(result).isEqualTo("<svg>pikchr</svg>".getBytes());
  }

  @Test
  public void should_report_the_error_first_with_its_location() {
    String stdout = """
      /*    1 */  box "Hello"
      /*    2 */  arrow
      /*    3 */  box "World" foo bar
                              ^^^
      ERROR: syntax error

      """;
    assertThatThrownBy(() -> Pikchr.COMMAND_STATUS_HANDLER.handle(1, stdout.getBytes(), new byte[0]))
      .isInstanceOfSatisfying(DiagramException.class, e -> {
        assertThat(e).hasMessage("""
          syntax error (line: 3, column: 13)
          /*    1 */  box "Hello"
          /*    2 */  arrow
          /*    3 */  box "World" foo bar
                                  ^^^""");
        assertThat(e.getReason()).isEqualTo("syntax error");
        assertThat(e.getLine()).isEqualTo(3);
        assertThat(e.getColumn()).isEqualTo(13);
      });
  }

  @Test
  public void should_report_the_location_of_an_error_in_the_first_column() {
    String stdout = "/*    1 */  @@@\n            ^\nERROR: syntax error\n\n";
    DiagramException e = Pikchr.parseError(stdout);
    assertThat(e.getLine()).isEqualTo(1);
    assertThat(e.getColumn()).isEqualTo(1);
  }

  @Test
  public void should_report_the_location_of_an_error_far_in_the_diagram() {
    // pikchr only prints the lines that precede the error
    String stdout = """
      /*  128 */  box "n128"
      /*  129 */  box "n129"
      /*  130 */  box "bad" qux
                            ^^^
      ERROR: no such variable

      """;
    DiagramException e = Pikchr.parseError(stdout);
    assertThat(e.getReason()).isEqualTo("no such variable");
    assertThat(e.getLine()).isEqualTo(130);
    assertThat(e.getColumn()).isEqualTo(11);
  }

  @Test
  public void should_report_the_location_of_an_error_in_a_macro() {
    // the error is in the body of the macro, pikchr also prints where the macro is called from
    String stdout = """
      /*    1 */  define g { box $1 zzz }
                                   ^^^
      ERROR: syntax error
      Called from:
      /*    2 */  define f { g($1) }
                             ^
      Called from:
      /*    4 */  f("x")
                  ^

      """;
    DiagramException e = Pikchr.parseError(stdout);
    assertThat(e).hasMessage("""
      syntax error (line: 1, column: 18)
      /*    1 */  define g { box $1 zzz }
                                   ^^^
      Called from:
      /*    2 */  define f { g($1) }
                             ^
      Called from:
      /*    4 */  f("x")
                  ^""");
    assertThat(e.getLine()).isEqualTo(1);
    assertThat(e.getColumn()).isEqualTo(18);
  }

  @Test
  public void should_not_report_a_column_when_the_text_before_the_error_is_not_ascii() {
    // pikchr does not count one character per non-ASCII character: the marker is under the closing quote, not under qux
    String stdout = "/*    1 */  box \"é日本\" qux\n                          ^^^\nERROR: syntax error\n\n";
    DiagramException e = Pikchr.parseError(stdout);
    assertThat(e).hasMessageStartingWith("syntax error (line: 1)\n");
    assertThat(e.getLine()).isEqualTo(1);
    assertThat(e.getColumn()).isNull();
  }

  @Test
  public void should_report_the_location_of_an_error_in_a_diagram_with_windows_line_endings() {
    String stdout = "/*    1 */  box \"a\"\r\n/*    2 */  box \"b\" qux\r\n                    ^^^\nERROR: syntax error\n\n";
    DiagramException e = Pikchr.parseError(stdout);
    assertThat(e.getLine()).isEqualTo(2);
    assertThat(e.getColumn()).isEqualTo(9);
  }

  @Test
  public void should_report_the_output_when_the_error_has_an_unexpected_format() {
    assertThatThrownBy(() -> Pikchr.COMMAND_STATUS_HANDLER.handle(2, "something went wrong\n".getBytes(), "out of memory\n".getBytes()))
      .isInstanceOf(DiagramException.class)
      .hasMessage("something went wrong\nout of memory\n (exit code 2)");
  }
}
