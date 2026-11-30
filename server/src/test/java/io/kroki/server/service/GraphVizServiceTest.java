package io.kroki.server.service;

import io.kroki.server.action.Commander;
import io.kroki.server.error.DiagramException;
import io.kroki.server.format.FileFormat;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.json.JsonObject;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.HashMap;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class GraphVizServiceTest {

  @Test
  public void should_call_graphviz_with_correct_arguments() throws Throwable {
    Vertx vertx = Vertx.vertx();
    Commander commanderMock = mock(Commander.class);
    when(commanderMock.execute(any(), any(String[].class))).thenReturn("<svg>graphviz</svg>".getBytes());
    HashMap<String, Object> config = new HashMap<>();
    config.put("KROKI_SAFE_MODE", "unsafe");
    config.put("KROKI_DOT_BIN_PATH", "/path/to/dot");
    Graphviz graphvizService = new Graphviz(vertx, new JsonObject(config), commanderMock);
    JsonObject options = new JsonObject();
    options.put("node-attribute-fontcolor", "Crimson");
    options.put("node-attribute-shape", "rect");
    options.put("layout", "neato");
    options.put("graph-attribute-fontcolor", "SteelBlue");
    options.put("graph-attribute-label", "Hello World");
    options.put("edge-attribute-color", "NavajoWhite");
    options.put("edge-attribute-arrowhead", "diamond");
    Buffer buffer = graphvizService.convert("{}", "graphviz", FileFormat.SVG, options).await(2, TimeUnit.SECONDS);
    assertThat(buffer.toString()).isEqualTo("<svg>graphviz</svg>");
    Mockito.verify(commanderMock).execute("{}".getBytes(), "/path/to/dot", "-Tsvg", "-Kneato", "-Nfontcolor=Crimson", "-Nshape=rect", "-Gfontcolor=SteelBlue", "-Glabel=Hello World", "-Ecolor=NavajoWhite", "-Earrowhead=diamond");
  }

  @Test
  public void should_return_the_output_when_the_command_succeeds() {
    byte[] result = Graphviz.COMMAND_STATUS_HANDLER.handle(0, "<svg>graphviz</svg>".getBytes(), "Warning: using box for unknown shape foo\n".getBytes());
    assertThat(result).isEqualTo("<svg>graphviz</svg>".getBytes());
  }

  @Test
  public void should_report_the_line_of_a_syntax_error() {
    String stderr = "Error: <stdin>: syntax error in line 3 near '->'\n";
    assertThatThrownBy(() -> Graphviz.COMMAND_STATUS_HANDLER.handle(1, new byte[0], stderr.getBytes()))
      .isInstanceOfSatisfying(DiagramException.class, e -> {
        assertThat(e).hasMessage("Error: <stdin>: syntax error in line 3 near '->' (exit code 1)");
        assertThat(e.getLine()).isEqualTo(3);
        assertThat(e.getColumn()).isNull();
      });
  }

  @Test
  public void should_report_the_line_of_a_syntax_error_that_follows_a_warning() {
    String stderr = """
      Warning: syntax ambiguity - badly delimited number '2n' in line 1 of <stdin> splits into two tokens
      Error: <stdin>: syntax error in line 12 scanning a quoted string (missing endquote? longer than 16384?)
      String starting:"x] }
      """;
    assertThatThrownBy(() -> Graphviz.COMMAND_STATUS_HANDLER.handle(1, new byte[0], stderr.getBytes()))
      .isInstanceOfSatisfying(DiagramException.class, e -> {
        assertThat(e).hasMessage(stderr.trim() + " (exit code 1)");
        assertThat(e.getLine()).isEqualTo(12);
      });
  }

  @Test
  public void should_not_include_the_partial_image_in_the_error_message() {
    // dot starts to write the image before it fails on an invalid HTML-like label
    byte[] partialPng = new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 0, 0, 0, 0x0d, 'I', 'H', 'D', 'R'};
    String stderr = """
      Error: not well-formed (invalid token) in line 1\s
      ... <TR><TD BGCOLOR="#333333" FONT COLOR="white"> ...
      in label of node n
      """;
    assertThatThrownBy(() -> Graphviz.COMMAND_STATUS_HANDLER.handle(1, partialPng, stderr.getBytes()))
      .isInstanceOfSatisfying(DiagramException.class, e -> {
        assertThat(e).hasMessage(stderr.trim() + " (exit code 1)");
        // the line is relative to the label, not to the diagram source
        assertThat(e.getLine()).isNull();
      });
  }

  @Test
  public void should_report_a_failure_without_an_error_message() {
    assertThatThrownBy(() -> Graphviz.COMMAND_STATUS_HANDLER.handle(137, "<svg>partial".getBytes(), new byte[0]))
      .isInstanceOf(DiagramException.class)
      .hasMessage("Graphviz failed without an error message (exit code 137)");
  }

  @Test
  public void should_report_the_error_of_the_dot_binary() {
    Assumptions.assumeTrue(isDotAvailable(), "dot is not available");
    Vertx vertx = Vertx.vertx();
    Graphviz graphvizService = new Graphviz(vertx, new JsonObject());
    String source = "digraph G {\n  a -> b\n  b -> -> c\n}";
    assertThatThrownBy(() -> graphvizService.convert(source, "graphviz", FileFormat.PNG, new JsonObject()).await(10, TimeUnit.SECONDS))
      .isInstanceOfSatisfying(DiagramException.class, e -> {
        assertThat(e).hasMessage("Error: <stdin>: syntax error in line 3 near '->' (exit code 1)");
        assertThat(e.getLine()).isEqualTo(3);
      });
    String invalidLabel = "digraph G {\n  n [label=<<TABLE><TR><TD BGCOLOR=\"#333333\" FONT COLOR=\"white\">x</TD></TR></TABLE>>]\n}";
    assertThatThrownBy(() -> graphvizService.convert(invalidLabel, "graphviz", FileFormat.PNG, new JsonObject()).await(10, TimeUnit.SECONDS))
      .isInstanceOfSatisfying(DiagramException.class, e -> {
        assertThat(e.getMessage()).startsWith("Error: not well-formed (invalid token) in line 1").endsWith("in label of node n (exit code 1)");
        assertThat(e.getLine()).isNull();
      });
  }

  private static boolean isDotAvailable() {
    try {
      return new ProcessBuilder("dot", "-V").redirectErrorStream(true).start().waitFor() == 0;
    } catch (Exception e) {
      return false;
    }
  }
}
