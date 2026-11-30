package io.kroki.server.action;

import io.kroki.server.error.DiagramException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// the outputs below were captured from the commands shipped with Kroki
class CommandErrorOutputTest {

  @Test
  void should_remove_the_logging_noise_and_the_stack_trace_of_a_java_command() {
    // umlet
    String output = """
      SLF4J: Failed to load class "org.slf4j.impl.StaticLoggerBinder".
      SLF4J: Defaulting to no-operation (NOP) logger implementation
      SLF4J: See http://www.slf4j.org/codes.html#StaticLoggerBinder for further details.
      Exception in thread "main" java.lang.IllegalArgumentException: Content is not allowed in prolog.
      \tat io.kroki.umlet.UmletConverter.convert(UmletConverter.java:37)
      \tat io.kroki.umlet.UmletCli.main(UmletCli.java:13)
      """;
    assertThat(CommandErrorOutput.clean(output)).isEqualTo("Content is not allowed in prolog.");
  }

  @Test
  void should_keep_the_lines_of_a_java_error_message() {
    // ditaa
    String output = """
      Exception in thread "main" java.lang.RuntimeException: Ambiguous input at position (68, 6):
          0123456789
       0 (   )
       1 ( * )
       2 ( * )

      \tat org.stathissideris.ditaa.text.TextGrid.followCell(TextGrid.java:1007)
      \tat org.stathissideris.ditaa.text.TextGrid.followCell(TextGrid.java:989)
      \tat org.stathissideris.ditaa.core.CommandLineConverter.main(CommandLineConverter.java:40)
      \tat NativeLauncher.main(NativeLauncher.java:9)
      \tat java.base@21.0.2/java.lang.invoke.LambdaForm$DMH/sa346b79c.invokeStaticInit(LambdaForm$DMH)
      \t... 3 more
      """;
    assertThat(CommandErrorOutput.clean(output)).isEqualTo("""
      Ambiguous input at position (68, 6):
          0123456789
       0 (   )
       1 ( * )
       2 ( * )""");
  }

  @Test
  void should_remove_the_traceback_of_a_python_command() {
    // wireviz
    String output = """
      Traceback (most recent call last):
        File "/tmp/onefile_54_1796051994_540756/__main__.py", line 4, in <module>
        File "/tmp/onefile_54_1796051994_540756/wireviz/wireviz.py", line 281, in main
        File "/tmp/onefile_54_1796051994_540756/wireviz/wireviz.py", line 123, in parse
      Exception: X9 is not in connectors
      """;
    assertThat(CommandErrorOutput.clean(output)).isEqualTo("Exception: X9 is not in connectors");
  }

  @Test
  void should_keep_the_location_of_a_python_error() {
    // wireviz, invalid YAML
    String output = """
      Traceback (most recent call last):
        File "/tmp/onefile_45_1796051994_415696/__main__.py", line 4, in <module>
        File "/tmp/onefile_45_1796051994_415696/yaml/scanner.py", line 115, in check_token
          self.fetch_more_tokens()
        File "/tmp/onefile_45_1796051994_415696/yaml/scanner.py", line 289, in stale_possible_simple_keys
      yaml.scanner.ScannerError: while scanning a simple key
        in "<unicode string>", line 4, column 1:
          <br><br>
          ^
      could not find expected ':'
        in "<unicode string>", line 5, column 3:
            A2_PN1:
            ^
      """;
    assertThat(CommandErrorOutput.clean(output)).isEqualTo("""
      yaml.scanner.ScannerError: while scanning a simple key
        in "<unicode string>", line 4, column 1:
          <br><br>
          ^
      could not find expected ':'
        in "<unicode string>", line 5, column 3:
            A2_PN1:
            ^""");
  }

  @Test
  void should_remove_the_stack_trace_of_a_node_command() {
    String output = """
      SyntaxError: JSON5: invalid end of input at 1:46
          at syntaxError (/usr/local/kroki/node_modules/json5/lib/parse.js:1110:17)
          at Object.parse (/usr/local/kroki/node_modules/json5/lib/parse.js:32:32)
          at Socket.<anonymous> (build/app.cjs:3326:5)
          at Array.map (<anonymous>)
          at node:internal/main/run_main_module:36:49
      """;
    assertThat(CommandErrorOutput.clean(output)).isEqualTo("SyntaxError: JSON5: invalid end of input at 1:46");
  }

  @Test
  void should_keep_a_message_that_is_not_a_stack_trace() {
    String output = "ERROR: 3,10-3,11: got unexpected token: '>', expected: some(...)\n";
    assertThat(CommandErrorOutput.clean(output)).isEqualTo("ERROR: 3,10-3,11: got unexpected token: '>', expected: some(...)");
    String latex = "! LaTeX Error: Missing \\begin{document}.\n\nSee the LaTeX manual or LaTeX Companion for explanation.\nl.3     at (0,0) node {x};\n";
    assertThat(CommandErrorOutput.clean(latex)).isEqualTo(latex.strip());
    // not a stack frame: a line of a TikZ diagram
    String tikz = "! Package tikz Error: Giving up on this path.\nl.4 \\node\n          at (0,0) {x};\n          at (1,1)\n";
    assertThat(CommandErrorOutput.clean(tikz)).isEqualTo(tikz.strip());
  }

  @Test
  void should_keep_the_output_when_nothing_else_is_left() {
    String output = "\tat io.kroki.umlet.UmletCli.main(UmletCli.java:13)\n";
    assertThat(CommandErrorOutput.clean(output)).isEqualTo("at io.kroki.umlet.UmletCli.main(UmletCli.java:13)");
  }

  @Test
  void should_clean_the_error_of_a_command_by_default() {
    CommandStatusHandler handler = new CommandStatusHandler() {
    };
    String stderr = "Exception in thread \"main\" java.lang.IllegalArgumentException: Content is not allowed in prolog.\n\tat io.kroki.umlet.UmletCli.main(UmletCli.java:13)\n";
    assertThatThrownBy(() -> handler.handle(1, new byte[0], stderr.getBytes()))
      .isInstanceOf(DiagramException.class)
      .hasMessage("Content is not allowed in prolog. (exit code 1)");
  }

  @Test
  void should_report_a_structured_error_as_is() {
    CommandStatusHandler handler = new CommandStatusHandler() {
    };
    String stderr = "{\"error\":{\"message\":\"Parse error at line 2 column 20, expected \\\"]\\\" but got end of file\",\"line\":2,\"column\":20}}\n";
    assertThatThrownBy(() -> handler.handle(1, new byte[0], stderr.getBytes()))
      .isInstanceOfSatisfying(DiagramException.class, e -> {
        assertThat(e).hasMessage("Parse error at line 2 column 20, expected \"]\" but got end of file");
        assertThat(e.getReason()).isEqualTo("Parse error at line 2 column 20, expected \"]\" but got end of file");
        assertThat(e.getLine()).isEqualTo(2);
        assertThat(e.getColumn()).isEqualTo(20);
      });
  }

  @Test
  void should_report_a_structured_error_without_location() {
    DiagramException e = CommandStatusHandler.parseStructuredError("{\"error\":{\"message\":\"Table b does not exist\"}}");
    assertThat(e).hasMessage("Table b does not exist");
    assertThat(e.getLine()).isNull();
    assertThat(e.getColumn()).isNull();
  }

  @Test
  void should_ignore_an_invalid_location_in_a_structured_error() {
    DiagramException e = CommandStatusHandler.parseStructuredError("{\"error\":{\"message\":\"Syntax error\",\"line\":0,\"column\":3}}");
    assertThat(e).hasMessage("Syntax error");
    assertThat(e.getLine()).isNull();
    // a column without a line is not a location
    assertThat(e.getColumn()).isNull();
  }

  @Test
  void should_not_read_an_output_that_is_not_a_structured_error() {
    assertThat(CommandStatusHandler.parseStructuredError("Error: <stdin>: syntax error in line 3 near '->'")).isNull();
    assertThat(CommandStatusHandler.parseStructuredError("{ signal: [")).isNull();
    assertThat(CommandStatusHandler.parseStructuredError("{\"error\":\"Syntax error\"}")).isNull();
    assertThat(CommandStatusHandler.parseStructuredError("{\"error\":{\"message\":\"\"}}")).isNull();
    assertThat(CommandStatusHandler.parseStructuredError("{\"message\":\"Syntax error\"}")).isNull();
    // the command printed something else along with the object
    assertThat(CommandStatusHandler.parseStructuredError("Warning: deprecated\n{\"error\":{\"message\":\"Syntax error\"}}")).isNull();
  }
}
