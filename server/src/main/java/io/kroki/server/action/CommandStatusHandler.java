package io.kroki.server.action;

import io.kroki.server.error.DiagramException;
import io.vertx.core.json.DecodeException;
import io.vertx.core.json.JsonObject;

import java.nio.charset.StandardCharsets;

/**
 * Turns the result of a command into the image, or into the error returned to the client.
 * <p>
 * A command that Kroki controls (the wrappers of this repository) reports an error as a JSON object on stderr,
 * the same object as a companion container:
 * <pre>{"error": {"message": "Parse error, expected \"]\" but got end of file", "line": 2, "column": 20}}</pre>
 * {@code line} and {@code column} are optional, they locate the error in the diagram source (1-based).
 * The message and the location are then returned to the client as is, nothing is extracted from a text.
 * <p>
 * Otherwise, the error is what the command printed, without the stack traces (see {@link CommandErrorOutput}).
 */
public interface CommandStatusHandler {

  default byte[] handle(int exitValue, byte[] stdout, byte[] stderr) {
    if (exitValue != 0) {
      DiagramException structuredError = parseStructuredError(new String(stderr, StandardCharsets.UTF_8));
      if (structuredError != null) {
        throw structuredError;
      }
      String errorMessage = CommandErrorOutput.clean(new String(stdout) + new String(stderr));
      throw new DiagramException(errorMessage + " (exit code " + exitValue + ")");
    }
    return stdout;
  }

  /**
   * @return the error reported by the command as a JSON object, or {@code null} if stderr is not such an object
   */
  static DiagramException parseStructuredError(String stderr) {
    String text = stderr.strip();
    if (!text.startsWith("{") || !text.endsWith("}")) {
      return null;
    }
    try {
      if (!(new JsonObject(text).getValue("error") instanceof JsonObject error) || !(error.getValue("message") instanceof String message) || message.isBlank()) {
        return null;
      }
      Integer line = Delegator.getPositiveInteger(error, "line");
      Integer column = line == null ? null : Delegator.getPositiveInteger(error, "column");
      return new DiagramException(message, message, line, column, -1, null);
    } catch (DecodeException e) {
      return null;
    }
  }
}
