package io.kroki.server.service;

import io.kroki.server.action.CommandStatusHandler;
import io.kroki.server.action.Commander;
import io.kroki.server.decode.DiagramSource;
import io.kroki.server.decode.SourceDecoder;
import io.kroki.server.error.DecodeException;
import io.kroki.server.error.DiagramException;
import io.kroki.server.format.FileFormat;
import io.kroki.server.option.DiagramOption;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.json.JsonObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class Pikchr implements DiagramService {

  private static final List<FileFormat> SUPPORTED_FORMATS = Collections.singletonList(FileFormat.SVG);
  private final Vertx vertx;
  private final String binPath;
  private final SourceDecoder sourceDecoder;
  private final Commander commander;

  // pikchr prints the lines that precede the error, a marker under the faulty token, then the error:
  //
  // /*    2 */  arrow
  // /*    3 */  box "World" foo bar
  //                         ^^^
  // ERROR: syntax error
  //
  // followed by one "Called from:" excerpt per macro call when the error is in the body of a macro.
  private static final Pattern SOURCE_LINE_RX = Pattern.compile("^/\\* +(\\d+) \\*/  (.*)$");
  private static final Pattern MARKER_LINE_RX = Pattern.compile("^ +\\^+$");
  private static final String ERROR_PREFIX = "ERROR: ";
  // length of the "/*    3 */  " prefix
  private static final int SOURCE_LINE_OFFSET = 12;

  /**
   * Reports the error printed by pikchr with its location in the diagram source.
   * <p>
   * pikchr prints the error after an excerpt of the diagram source: the message starts with the error and its location,
   * followed by the excerpt.
   */
  static final CommandStatusHandler COMMAND_STATUS_HANDLER = new CommandStatusHandler() {
    @Override
    public byte[] handle(int exitValue, byte[] stdout, byte[] stderr) {
      if (exitValue == 0) {
        return stdout;
      }
      // pikchr prints the error on stdout
      DiagramException diagramException = parseError(new String(stdout, StandardCharsets.UTF_8));
      if (diagramException != null) {
        throw diagramException;
      }
      return CommandStatusHandler.super.handle(exitValue, stdout, stderr);
    }
  };

  /**
   * @return the error with its location, or {@code null} if the output of pikchr does not have the expected format
   */
  static DiagramException parseError(String output) {
    List<String> lines = new ArrayList<>(output.lines().toList());
    for (int i = 1; i < lines.size() - 1; i++) {
      Matcher sourceLine = SOURCE_LINE_RX.matcher(lines.get(i - 1));
      if (!MARKER_LINE_RX.matcher(lines.get(i)).matches() || !sourceLine.matches() || !lines.get(i + 1).startsWith(ERROR_PREFIX)) {
        continue;
      }
      String reason = lines.get(i + 1).substring(ERROR_PREFIX.length()).trim();
      int line = Integer.parseInt(sourceLine.group(1));
      Integer column = getColumn(sourceLine.group(2), lines.get(i).indexOf('^') - SOURCE_LINE_OFFSET);
      String location = column == null ? "line: " + line : "line: " + line + ", column: " + column;
      // the error is in the first line of the message, do not repeat it after the excerpt
      lines.remove(i + 1);
      String excerpt = String.join("\n", lines).stripTrailing();
      return new DiagramException(reason + " (" + location + ")\n" + excerpt, reason, line, column, -1, null);
    }
    return null;
  }

  /**
   * @param text   the line of the diagram source
   * @param offset the position of the marker in the line (0-based)
   * @return the column (1-based), or {@code null} when the marker cannot be trusted:
   * pikchr does not count a character per non-ASCII character, the marker is shifted when the text before it has any
   */
  private static Integer getColumn(String text, int offset) {
    if (offset < 0 || offset > text.length()) {
      return null;
    }
    for (int i = 0; i < offset; i++) {
      if (text.charAt(i) > 127) {
        return null;
      }
    }
    return offset + 1;
  }

  public Pikchr(Vertx vertx, JsonObject config) {
    this(vertx, config, new Commander(config, COMMAND_STATUS_HANDLER));
  }

  Pikchr(Vertx vertx, JsonObject config, Commander commander) {
    this.vertx = vertx;
    this.binPath = config.getString("KROKI_PIKCHR_BIN_PATH", "pikchr");
    this.sourceDecoder = new SourceDecoder() {
      @Override
      public String decode(String encoded) throws DecodeException {
        return DiagramSource.decode(encoded);
      }
    };
    this.commander = commander;
  }

  @Override
  public List<FileFormat> getSupportedFormats() {
    return SUPPORTED_FORMATS;
  }

  @Override
  public SourceDecoder getSourceDecoder() {
    return sourceDecoder;
  }

  @Override
  public String getVersion() {
    return "85e65b9686";
  }

  @Override
  public List<DiagramOption> getOptions() {
    return List.of();
  }

  @Override
  public Future<Buffer> convert(String sourceDecoded, String serviceName, FileFormat fileFormat, JsonObject options) {
    return vertx.executeBlocking(() -> {
      byte[] result = pikchr(sourceDecoded.getBytes());
      return Buffer.buffer(result);
    });
  }

  private byte[] pikchr(byte[] source) throws IOException, InterruptedException, IllegalStateException {
    return commander.execute(source, binPath, "--svg-only", "-");
  }
}
