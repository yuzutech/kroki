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
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class Graphviz implements DiagramService {

  private static final List<FileFormat> SUPPORTED_FORMATS = Arrays.asList(FileFormat.PNG, FileFormat.SVG, FileFormat.JPEG, FileFormat.PDF);

  private static final String NODE_ATTRIBUTE_PREFIX = "node-attribute-";
  private static final String GRAPH_ATTRIBUTE_PREFIX = "graph-attribute-";
  private static final String EDGE_ATTRIBUTE_PREFIX = "edge-attribute-";
  private static final DiagramOption SCALE = DiagramOption.value("scale", "Scale factor for the rendered diagram.");
  private static final DiagramOption LAYOUT = DiagramOption.value("layout", "Graphviz layout engine to use, for example dot or neato.");
  private static final DiagramOption NODE_ATTRIBUTE = DiagramOption.prefix(NODE_ATTRIBUTE_PREFIX, "Set a default node attribute, for instance node-attribute-shape=box.");
  private static final DiagramOption GRAPH_ATTRIBUTE = DiagramOption.prefix(GRAPH_ATTRIBUTE_PREFIX, "Set a graph attribute, for instance graph-attribute-rankdir=LR.");
  private static final DiagramOption EDGE_ATTRIBUTE = DiagramOption.prefix(EDGE_ATTRIBUTE_PREFIX, "Set a default edge attribute, for instance edge-attribute-color=red.");

  private final Vertx vertx;
  private final String binPath;
  private final SourceDecoder sourceDecoder;
  private final Commander commander;

  // dot reads the diagram source from stdin, "line N" is a line of the diagram source.
  // An error in an HTML-like label ("Error: syntax error in line 1 ... in label of node a") is not matched on purpose:
  // the line is relative to the label, not to the diagram source.
  private static final Pattern SYNTAX_ERROR_LINE_RX = Pattern.compile("<stdin>: syntax error in line (\\d+)");

  /**
   * Reports the error written by dot on stderr, and the line of the diagram source when dot names it.
   * <p>
   * When dot fails after it started to write the image (for instance, on an invalid HTML-like label),
   * stdout contains a partial image (binary data for a PNG) which must not be part of the error message.
   */
  static final CommandStatusHandler COMMAND_STATUS_HANDLER = new CommandStatusHandler() {
    @Override
    public byte[] handle(int exitValue, byte[] stdout, byte[] stderr) {
      if (exitValue == 0) {
        return stdout;
      }
      String errorMessage = new String(stderr, StandardCharsets.UTF_8).trim();
      if (errorMessage.isEmpty()) {
        // killed (out of memory...) or crashed
        throw new DiagramException("Graphviz failed without an error message (exit code " + exitValue + ")");
      }
      String message = errorMessage + " (exit code " + exitValue + ")";
      Matcher matcher = SYNTAX_ERROR_LINE_RX.matcher(errorMessage);
      Integer line = matcher.find() ? Integer.valueOf(matcher.group(1)) : null;
      throw new DiagramException(message, message, line, null, -1, null);
    }
  };

  public Graphviz(Vertx vertx, JsonObject config) {
    this(vertx, config, new Commander(config, COMMAND_STATUS_HANDLER));
  }

  Graphviz(Vertx vertx, JsonObject config, Commander commander) {
    this.vertx = vertx;
    this.binPath = config.getString("KROKI_DOT_BIN_PATH", "dot");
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
    // renovate: datasource=gitlab-releases depName=graphviz/graphviz registryUrl=https://gitlab.com
    return "16.1.1";
  }

  @Override
  public List<DiagramOption> getOptions() {
    return List.of(SCALE, LAYOUT, NODE_ATTRIBUTE, GRAPH_ATTRIBUTE, EDGE_ATTRIBUTE);
  }

  @Override
  public Future<Buffer> convert(String sourceDecoded, String serviceName, FileFormat fileFormat, JsonObject options) {
    return vertx.executeBlocking(() -> {
      byte[] result = dot(sourceDecoded.getBytes(), fileFormat.getName(), options);
      return Buffer.buffer(result);
    });
  }

  private byte[] dot(byte[] source, String format, JsonObject options) throws IOException, InterruptedException, IllegalStateException {
    List<String> commands = new ArrayList<>();
    commands.add(binPath);
    // Supported format:
    // canon cmap cmapx cmapx_np dot dot_json eps fig gd gd2 gif gv imap imap_np ismap
    // jpe jpeg jpg json json0 mp pdf pic plain plain-ext
    // png pov ps ps2
    // svg svgz tk vml vmlz vrml wbmp x11 xdot xdot1.2 xdot1.4 xdot_json xlib
    commands.add("-T" + format);
    String scale = SCALE.get(options);
    if (scale != null) {
      commands.add("-s" + scale);
    }
    String layout = LAYOUT.get(options);
    if (layout != null) {
      commands.add("-K" + layout);
    }
    NODE_ATTRIBUTE.getAll(options).forEach((name, value) -> commands.add("-N" + name + "=" + value));
    GRAPH_ATTRIBUTE.getAll(options).forEach((name, value) -> commands.add("-G" + name + "=" + value));
    EDGE_ATTRIBUTE.getAll(options).forEach((name, value) -> commands.add("-E" + name + "=" + value));
    return commander.execute(source, commands.toArray(new String[0]));
  }
}
