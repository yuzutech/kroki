package io.kroki.server.service;

import io.kroki.server.action.CommandStatusHandler;
import io.kroki.server.action.Commander;
import io.kroki.server.decode.DiagramSource;
import io.kroki.server.decode.SourceDecoder;
import io.kroki.server.error.DecodeException;
import io.kroki.server.error.DiagramException;
import io.kroki.server.format.FileFormat;
import io.kroki.server.option.DiagramOption;
import io.kroki.server.security.SafeMode;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.json.JsonObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static java.util.Map.entry;

public class D2 implements DiagramService {

  private static final List<FileFormat> SUPPORTED_FORMATS = Collections.singletonList(FileFormat.SVG);
  private static final DiagramOption LAYOUT = DiagramOption.oneOf("layout", "Layout engine. When missing, the engine set in the diagram (d2-config) is used, dagre otherwise.", "dagre", "elk", "tala");
  private static final DiagramOption THEME = DiagramOption.value("theme", "Built-in theme name or numeric theme ID.");
  private static final DiagramOption DARK_THEME = DiagramOption.value("dark-theme", "Built-in theme name or numeric theme ID, used when the browser is in dark mode.");
  private static final DiagramOption PAD = DiagramOption.value("pad", "Padding around the rendered diagram.");
  private static final DiagramOption ANIMATE_INTERVAL = DiagramOption.value("animate-interval", "Interval between animation frames.");
  private static final DiagramOption SKETCH = DiagramOption.flag("sketch", "Render the diagram in a hand-drawn sketch style.");
  private static final DiagramOption SCALE = DiagramOption.value("scale", "Scale factor for the rendered diagram.");

  // d2 reports each local file it was not allowed to read (--allow-local-files=false), for instance:
  // err: failed to bundle image: imageasset: classify source "./logo.png": localfile: access denied: local-file access is disabled
  // err: failed to compile -: -:1:4: failed to import "file.d2": localfile: access denied: local-file access is disabled
  private static final Pattern LOCAL_FILE_DENIED_RX = Pattern.compile("\"([^\"\n]+)\": localfile: access denied");

  /**
   * Reports the error written by d2 on stderr.
   * <p>
   * When d2 fails after rendering the diagram (for instance, when it cannot embed an icon), stdout contains
   * a partial render which must not be part of the error message.
   */
  static final CommandStatusHandler COMMAND_STATUS_HANDLER = new CommandStatusHandler() {
    @Override
    public byte[] handle(int exitValue, byte[] stdout, byte[] stderr) {
      if (exitValue == 0) {
        return stdout;
      }
      String errorMessage = new String(stderr, StandardCharsets.UTF_8).trim();
      Set<String> localFiles = new LinkedHashSet<>();
      Matcher matcher = LOCAL_FILE_DENIED_RX.matcher(errorMessage);
      while (matcher.find()) {
        localFiles.add(matcher.group(1));
      }
      if (!localFiles.isEmpty()) {
        String names = localFiles.stream().map(name -> '"' + name + '"').collect(Collectors.joining(", "));
        throw new DiagramException("Unable to read " + names + " because local file access is disabled. " +
          "An icon, an image or an import cannot name a local file unless Kroki is running in UNSAFE mode.");
      }
      if (errorMessage.isEmpty()) {
        return CommandStatusHandler.super.handle(exitValue, stdout, stderr);
      }
      throw new DiagramException(errorMessage + " (exit code " + exitValue + ")");
    }
  };

  private final Vertx vertx;
  private final String binPath;
  private final SourceDecoder sourceDecoder;
  private final Commander commander;
  private final SafeMode safeMode;

  private final Map<String, Integer> builtinThemes = Map.ofEntries(
    entry("default", 0),
    entry("neutral-gray", 1),
    entry("flagship-terrastruct", 3),
    entry("cool-classics", 4),
    entry("mixed-berry-blue", 5),
    entry("grape-soda", 6),
    entry("aubergine", 7),
    entry("colorblind-clear", 8),
    entry("vanilla-nitro-cola", 100),
    entry("orange-creamsicle", 101),
    entry("shirley-temple", 102),
    entry("earth-tones", 103),
    entry("everglade-green", 104),
    entry("buttered-toast", 105),
    entry("dark-mauve", 200),
    entry("dark-flagship-terrastruct", 201),
    entry("terminal", 300),
    entry("terminal-grayscale", 301),
    entry("origami", 302),
    entry("c4", 303)
  );

  public D2(Vertx vertx, JsonObject config) {
    this(vertx, config, new Commander(config, COMMAND_STATUS_HANDLER));
  }

  D2(Vertx vertx, JsonObject config, Commander commander) {
    this.vertx = vertx;
    this.binPath = config.getString("KROKI_D2_BIN_PATH", "d2");
    this.sourceDecoder = new SourceDecoder() {
      @Override
      public String decode(String encoded) throws DecodeException {
        return DiagramSource.decode(encoded);
      }
    };
    this.commander = commander;
    this.safeMode = SafeMode.get(config.getString("KROKI_SAFE_MODE", "secure"), SafeMode.SECURE);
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
    // renovate: datasource=github-releases depName=d2lang/d2 extractVersion=^v(?<version>.*)$
    return "0.10.0";
  }

  @Override
  public List<DiagramOption> getOptions() {
    return List.of(LAYOUT, THEME, DARK_THEME, PAD, ANIMATE_INTERVAL, SKETCH, SCALE);
  }

  @Override
  public Future<Buffer> convert(String sourceDecoded, String serviceName, FileFormat fileFormat, JsonObject options) {
    return vertx.executeBlocking(() -> {
      byte[] result = d2(sourceDecoded.getBytes(), options);
      return Buffer.buffer(result);
    });
  }

  private byte[] d2(byte[] source, JsonObject options) throws IOException, InterruptedException, IllegalStateException {
    List<String> commands = new ArrayList<>();
    commands.add(binPath);
    if (safeMode != SafeMode.UNSAFE) {
      // An icon or an image may name a local path or a URL, which d2 would otherwise read or fetch,
      // and embed in the output. An import may name a local file, which d2 would otherwise read.
      commands.add("--allow-local-files=false");
      commands.add("--bundle=false");
    }
    String layout = LAYOUT.get(options);
    if ("elk".equals(layout) || "tala".equals(layout)) {
      // Only pass the layout argument if an alternate layout engine is requested (default is 'dagre'),
      // so that the layout engine selected in the diagram (`d2-config`) is not overridden
      commands.add("--layout=" + layout);
    }
    String theme = THEME.get(options);
    if (theme != null) {
      int themeId = 0;
      Integer builtinThemeId = builtinThemes.get(theme.toLowerCase().replaceAll("\\s", "-"));
      if (builtinThemeId != null) {
        themeId = builtinThemeId;
      } else {
        try {
          themeId = Integer.parseInt(theme, 10);
        } catch (NumberFormatException e) {
          // ignore, fallback to 0
        }
      }
      commands.add("--theme=" + themeId);
    }
    String darkTheme = DARK_THEME.get(options);
    if (darkTheme != null) {
      int themeId = 0;
      Integer builtinThemeId = builtinThemes.get(darkTheme.toLowerCase().replaceAll("\\s", "-"));
      if (builtinThemeId != null) {
        themeId = builtinThemeId;
      } else {
        try {
          themeId = Integer.parseInt(darkTheme, 10);
        } catch (NumberFormatException e) {
          // ignore, fallback to 0
        }
      }
      commands.add("--dark-theme=" + themeId);
    }
    String pad = PAD.get(options);
    if (pad != null) {
      commands.add("--pad=" + pad);
    }
    String animateInterval = ANIMATE_INTERVAL.get(options);
    if (animateInterval != null) {
      commands.add("--animate-interval=" + animateInterval);
    }
    if (SKETCH.isEnabled(options)) {
      commands.add("--sketch");
    }
    String scale = SCALE.get(options);
    if (scale != null) {
      commands.add("--scale=" + scale);
    }
    commands.add("-"); // read from stdin
    return commander.execute(source, commands.toArray(new String[0]));
  }
}
