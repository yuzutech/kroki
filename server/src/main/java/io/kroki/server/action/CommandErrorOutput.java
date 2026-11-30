package io.kroki.server.action;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Cleans what a command printed before it failed, to keep what tells the client how to fix the diagram.
 * <p>
 * Diagram libraries written in Java, JavaScript or Python print a stack trace when they reject a diagram.
 * A stack trace names files of the server and hides the message, sometimes behind dozens of lines.
 */
public final class CommandErrorOutput {

  // Java: "\tat io.kroki.umlet.UmletCli.main(UmletCli.java:13)", a qualified method name followed by its source
  private static final Pattern JAVA_STACK_FRAME_RX = Pattern.compile("^\\s+at [\\w.$@/<>-]+\\.[\\w$<>]+\\(.*\\)$");
  // Node.js: "    at parse (/usr/local/lib/parser.js:12:15)", "    at node:internal/main:10:5", "    at Array.map (<anonymous>)"
  private static final Pattern NODE_STACK_FRAME_RX = Pattern.compile("^\\s+at .*(?::\\d+:\\d+\\)?|\\(<anonymous>\\)|\\(native\\))$");
  // "\t... 12 more"
  private static final Pattern OMITTED_STACK_FRAMES_RX = Pattern.compile("^\\s+\\.\\.\\. \\d+ (?:more|common frames omitted)$");
  // "  File "/tmp/onefile_45_1796051994_415696/yaml/scanner.py", line 115, in check_token"
  private static final Pattern PYTHON_STACK_FRAME_RX = Pattern.compile("^ {2}File \".*\", line \\d+(?:, in .*)?$");
  private static final String PYTHON_TRACEBACK = "Traceback (most recent call last):";
  // a Java logging library that reports its own configuration
  private static final String SLF4J_PREFIX = "SLF4J:";
  // "Exception in thread "main" java.lang.IllegalArgumentException: Content is not allowed in prolog."
  private static final Pattern JAVA_UNCAUGHT_EXCEPTION_RX = Pattern.compile("^Exception in thread \"[^\"]*\" (?:[\\w.$]+: )?");

  private CommandErrorOutput() {
  }

  /**
   * @param output what the command printed (stdout and stderr)
   * @return the output without stack traces and logging noise, or the output as is if nothing else is left
   */
  public static String clean(String output) {
    List<String> lines = new ArrayList<>();
    boolean pythonTraceback = false;
    for (String line : output.lines().toList()) {
      if (line.equals(PYTHON_TRACEBACK)) {
        pythonTraceback = true;
        continue;
      }
      if (pythonTraceback) {
        // a frame is followed by the line of code when the source is available
        if (PYTHON_STACK_FRAME_RX.matcher(line).matches() || line.startsWith("    ")) {
          continue;
        }
        pythonTraceback = false;
      }
      if (line.startsWith(SLF4J_PREFIX) || JAVA_STACK_FRAME_RX.matcher(line).matches() || NODE_STACK_FRAME_RX.matcher(line).matches() || OMITTED_STACK_FRAMES_RX.matcher(line).matches()) {
        continue;
      }
      lines.add(JAVA_UNCAUGHT_EXCEPTION_RX.matcher(line).replaceFirst(""));
    }
    String cleaned = String.join("\n", lines).strip();
    return cleaned.isEmpty() ? output.strip() : cleaned;
  }
}
