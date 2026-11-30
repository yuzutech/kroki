package io.kroki.server.service;

import io.kroki.server.action.Commander;
import io.kroki.server.decode.DiagramSource;
import io.kroki.server.decode.SourceDecoder;
import io.kroki.server.error.DecodeException;
import io.kroki.server.format.FileFormat;
import io.kroki.server.option.DiagramOption;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.json.JsonObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class Predictygraph implements DiagramService {

  private static final List<FileFormat> SUPPORTED_FORMATS = Collections.singletonList(FileFormat.SVG);
  private static final String[] THEMES = {
    "catppuccin-frappe", "catppuccin-latte", "catppuccin-macchiato", "catppuccin-mocha", "default", "dracula",
    "github-light", "gruvbox-dark", "hami", "nord", "solarized-dark", "solarized-light", "trunkline"
  };
  private static final DiagramOption THEME = DiagramOption.oneOf("theme", "Color theme.", THEMES);
  private static final DiagramOption DARK_THEME = DiagramOption.oneOf("dark-theme", "Theme used when the viewer prefers a dark color scheme.", THEMES);
  private static final DiagramOption ANIMATE = DiagramOption.flag("animate", "Keep the diagram's animations (moving edges, pulsing borders) instead of rendering the first frame.");

  private final Vertx vertx;
  private final String binPath;
  private final SourceDecoder sourceDecoder;
  private final Commander commander;

  public Predictygraph(Vertx vertx, JsonObject config, Commander commander) {
    this.vertx = vertx;
    this.binPath = config.getString("KROKI_PREDICTYGRAPH_BIN_PATH", "predictygraph");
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
    // renovate: datasource=npm depName=predictygraph
    return "0.5.0";
  }

  @Override
  public List<DiagramOption> getOptions() {
    return List.of(THEME, DARK_THEME, ANIMATE);
  }

  @Override
  public Future<Buffer> convert(String sourceDecoded, String serviceName, FileFormat fileFormat, JsonObject options) {
    return vertx.executeBlocking(() -> {
      byte[] result = predictygraph(sourceDecoded.getBytes(), options);
      return Buffer.buffer(result);
    });
  }

  private byte[] predictygraph(byte[] source, JsonObject options) throws IOException, InterruptedException, IllegalStateException {
    // The renderer never reads files or makes network requests: images must be data: or http(s) URLs,
    // and `css "file"` is refused, so there is nothing to restrict per safe mode.
    List<String> commands = new ArrayList<>();
    commands.add(binPath);
    // One argument per option, so a value starting with '-' is never read as a flag.
    String theme = THEME.get(options);
    if (theme != null) {
      commands.add("--theme=" + theme);
    }
    String darkTheme = DARK_THEME.get(options);
    if (darkTheme != null) {
      commands.add("--dark-theme=" + darkTheme);
    }
    if (ANIMATE.isEnabled(options)) {
      commands.add("--animate");
    }
    return commander.execute(source, commands.toArray(new String[0]));
  }
}
