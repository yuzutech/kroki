package io.kroki.server.service;

import io.kroki.server.action.DitaaContext;
import io.kroki.server.decode.DiagramSource;
import io.kroki.server.decode.SourceDecoder;
import io.kroki.server.error.BadRequestException;
import io.kroki.server.error.DecodeException;
import io.kroki.server.error.DiagramException;
import io.kroki.server.error.ErrorType;
import io.kroki.server.error.UnsupportedFormatException;
import io.kroki.server.format.FileFormat;
import io.kroki.server.log.Logging;
import io.kroki.server.option.DiagramOption;
import io.kroki.server.security.SafeMode;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.json.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class Plantuml implements DiagramService {

  /**
   * Extracts the target of the include/includeurl/includesub directive.
   * he first and only matching group is the target.
   * <p/>
   * We ignore any subpart/sub-document identifiers, i.e. anything after a {@code !} in the include name
   * <p/>
   * We ignore any trailing comments on the line, i.e. anything after a {@code #} in the include line
   * <p/>
   * The path should contain any character except a space (unless the space is escaped).
   * <p/>
   * Some sample patterns:
   * <ul>
   *   <li>{@code !include &lt;some/stdlib&gt;} includes a file from the stdlib</li>
   *   <li>{@code !include http://some/url} includes an external resource by URL</li>
   *   <li>{@code !include /absolute/file/path} includes a file from the filesystem</li>
   *   <li>{@code !include search-path-file} includes a file on the "plantuml.include.path"</li>
   *   <li>{@code !include search-path-file!2} includes the 3rd document in a file on the "plantuml.include.path"</li>
   *   <li>{@code !includesub search-path-file!SUBID} includes the SUBID subpart of a file on the "plantuml.include.path"</li>
   *   <li>{@code !includeurl http://some/url} deprecated include of an external resource by URL</li>
   *   <li>{@code !include /some/path\ with\ spaces} an absolute path with escaped spaces</li>
   *   <li>{@code !include /absolute/file/path # home directory} an absolute path with a trailing comment (#)</li>
   * </ul>
   *
   * @see <a href="https://plantuml.com/preprocessing">PlantUML Preprocessing</a>
   */
  public static final Pattern INCLUDE_RX = Pattern.compile("^\\s*!include(?:url|sub)?\\s+(?<path>(?:(?<=\\\\)[ ]|[^ ])+)(.*)");
  private static final Pattern STARTDITAA_BLOCK_RX = Pattern.compile("(?:^| +)@startditaa(?<opts>[ \\t][^\\n]*)?\\n(?<source>.*?) *@endditaa", Pattern.MULTILINE | Pattern.DOTALL);
  private static final Pattern DITAA_KEYWORD_BOCK_RX = Pattern.compile("@startuml(:?\\s*)(?:^| +)ditaa(?:(?:\\((?<opts>[^)]*)\\))?| *)\\n(?<source>.*?) *@end(?:ditaa|uml)", Pattern.MULTILINE | Pattern.DOTALL);
  private static final Pattern START_BLOCK_RX = Pattern.compile("^(@start.*\\n)");
  private static final Pattern START_LINE_RX = Pattern.compile("^\\s*@start", Pattern.MULTILINE);
  private static final Pattern LINE_BREAK_RX = Pattern.compile("\\r\\n|\\r|\\n");

  private static final Logger logger = LoggerFactory.getLogger(Plantuml.class);
  private static final List<FileFormat> SUPPORTED_FORMATS = Arrays.asList(FileFormat.PNG, FileFormat.SVG, FileFormat.PDF, FileFormat.BASE64, FileFormat.TXT, FileFormat.UTXT);
  private static final Pattern STDLIB_PATH_RX = Pattern.compile("<([-.a-zA-Z0-9]+)/[^>]+>");

  private final Vertx vertx;
  private final PlantumlCommand plantumlCommand;
  private final DitaaCommand ditaaCommand;
  private final SafeMode safeMode;
  private final Logging logging;
  private static final String c4 = read("c4.puml");
  // context includes c4
  private static final String c4Context = c4 + read("c4_context.puml");
  // container includes context
  private static final String c4Container = c4Context + read("c4_container.puml");
  // component includes container
  private static final String c4Component = c4Container + read("c4_component.puml");
  // deployment includes container
  private static final String c4Deployment = c4Container + read("c4_deployment.puml");
  // dynamic includes component
  private static final String c4Dynamic = c4Component + read("c4_dynamic.puml");
  // sequence includes component
  private static final String c4Sequence = c4Component + read("c4_sequence.puml");
  private final SourceDecoder sourceDecoder;
  private final List<Pattern> includeWhitelist;
  private static final List<String> STDLIB = Arrays.asList(
    "archimate",
    "aws",
    "awslib",
    "azure",
    "c4",
    "classy",
    "cloudinsight",
    "cloudogu",
    "domainstory",
    "elastic",
    "kubernetes",
    "logos",
    "material",
    "office",
    "osa",
    "tupadr3",
    "awslib",
    "awslib10",
    "awslib14",
    "bootstrap",
    "bootstrap1.12.1",
    "bootstrap1.13.1",
    "classy-c4",
    "edgy",
    "eip",
    "gcp",
    "k8s",
    "material2.1.19",
    "material7.4.47",
    "osa2"
  );

  public Plantuml(Vertx vertx, JsonObject config) {
    this.vertx = vertx;
    this.safeMode = SafeMode.get(config.getString("KROKI_SAFE_MODE", "secure"), SafeMode.SECURE);
    this.sourceDecoder = new SourceDecoder() {
      @Override
      public String decode(String encoded) throws DecodeException {
        return DiagramSource.plantumlDecode(encoded);
      }
    };
    this.plantumlCommand = new PlantumlCommand(this.safeMode, config);
    this.ditaaCommand = new DitaaCommand(config);
    this.includeWhitelist = parseIncludeWhitelist(config);
    this.logging = new Logging(logger);
  }

  static List<Pattern> parseIncludeWhitelist(JsonObject config) {
    String filename = config.getString("KROKI_PLANTUML_INCLUDE_WHITELIST");
    List<Pattern> result = new ArrayList<>();
    if (filename != null) {
      final Path path = Paths.get(filename);
      if (Files.isRegularFile(path)) {
        try {
          try (Stream<String> lines = Files.lines(path)) {
            lines.map(String::trim).filter(s -> !s.isEmpty()).flatMap(regex -> {
              try {
                return Stream.of(Pattern.compile(regex));
              } catch (PatternSyntaxException e) {
                logger.warn("Ignoring invalid regex '{}' in '{}'", regex, filename, e);
                return Stream.empty();
              }
            }).forEach(result::add);
          }
        } catch (IOException e) {
          logger.warn("Unable to read the PlantUML whitelist file '{}'", filename, e);
          return Collections.emptyList();
        }
      } else {
        logger.warn("Unable to read the PlantUML whitelist file '{}' as it is not a regular file", filename);
      }
    }
    for (int i = 0; true; i++) {
      final String regex = config.getString("KROKI_PLANTUML_INCLUDE_WHITELIST_" + i);
      if (regex == null || regex.trim().isEmpty()) {
        // stop at the first missing index
        break;
      }
      try {
        result.add(Pattern.compile(regex.trim()));
      } catch (PatternSyntaxException e) {
        logger.warn("Ignoring invalid regex '{}' from KROKI_PLANTUML_INCLUDE_WHITELIST_{}", regex.trim(), i, e);
      }
    }
    return result;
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
    // renovate: datasource=github-releases depName=plantuml/plantuml extractVersion=^v(?<version>\d+\.\d+\.\d+)$
    return "1.2026.10";
  }

  @Override
  public List<DiagramOption> getOptions() {
    return Stream.concat(ditaaCommand.getOptions().stream(), plantumlCommand.getOptions().stream()).toList();
  }

  @Override
  public Future<Buffer> convert(String sourceDecoded, String serviceName, FileFormat fileFormat, JsonObject options) {
    final String theme;
    try {
      theme = PlantumlCommand.themeName(options);
    } catch (BadRequestException e) {
      return Future.failedFuture(e);
    }
    String source;
    // line in the diagram source (1-based) of each line sent to PlantUML, 0 for a line added by Kroki
    List<Integer> sourceLines = new ArrayList<>();
    try {
      source = prepare(sourceDecoded, this.safeMode, this.includeWhitelist, sourceLines);
    } catch (IOException e) {
      if (e instanceof UnsupportedEncodingException) {
        return Future.failedFuture(new BadRequestException("Characters must be encoded in UTF-8.", e, ErrorType.DECODE));
      } else {
        return Future.failedFuture(e);
      }
    }
    final String primeSource = source;
    DitaaContext ditaaContext = findDitaaContext(source);
    if (ditaaContext != null) {
      if (!DitaaCommand.SUPPORTED_FORMATS.contains(fileFormat)) {
        // Ditaa would return a PNG image whatever the requested format is
        return Future.failedFuture(new UnsupportedFormatException(fileFormat.getName(), "ditaa", DitaaCommand.SUPPORTED_FORMATS));
      }
      logging.reroute("plantuml", "ditaa", ditaaContext.getSource(), fileFormat);
      // the options of the request take precedence over the options written in the diagram
      JsonObject ditaaOptions = DitaaCommand.parseOptions(ditaaContext.getOptions()).mergeIn(options);
      // found a ditaa context, delegate to the optimized ditaa service
      return vertx.executeBlocking(() -> Buffer.buffer(ditaaCommand.convert(ditaaContext.getSource(), fileFormat, ditaaOptions)));
    } else {
      // ...otherwise, continue with PlantUML
      return vertx.executeBlocking(() -> {
        String sourceWithTheme = withTheme(primeSource, theme, sourceLines);
        try {
          byte[] data = this.plantumlCommand.convert(sourceWithTheme, fileFormat, options);
          return Buffer.buffer(data);
        } catch (DiagramException e) {
          throw locate(e, sourceWithTheme, sourceLines);
        }
      });
    }
  }

  /**
   * Prepare the diagram source before sending it to PlantUML.
   *
   * @param sourceLines receives, for each line of the result, the line in the diagram source (1-based) it comes from, or 0 for a line added by Kroki
   */
  static String prepare(String sourceDecoded, SafeMode safeMode, Collection<Pattern> includeWhitelist, List<Integer> sourceLines) throws IOException {
    String source = sanitize(sourceDecoded, safeMode, includeWhitelist, sourceLines);
    int start = 0;
    while (start < source.length() && source.charAt(start) <= ' ') {
      start++;
    }
    // leading blank lines are removed
    sourceLines.subList(0, Math.min(countLineBreaks(source.substring(0, start)), sourceLines.size())).clear();
    source = source.trim();
    if (!source.startsWith("@start")) {
      // the @startuml line is added
      sourceLines.add(0, 0);
    }
    return withDelimiter(source);
  }

  /**
   * Add a !theme directive to the diagram source.
   * The source is already sanitized, so the theme must be a validated name (see {@link PlantumlCommand#themeName(JsonObject)}).
   */
  static String withTheme(String source, String theme, List<Integer> sourceLines) {
    if (theme != null && !theme.trim().isEmpty()) {
      // add !theme directive just after the @start directive
      Matcher startBlockMatcher = START_BLOCK_RX.matcher(source);
      if (startBlockMatcher.find()) {
        sourceLines.add(1, 0);
        return startBlockMatcher.replaceFirst("$1" + Matcher.quoteReplacement("!theme " + theme + "\n"));
      }
    }
    return source;
  }

  /**
   * Translate the line reported by PlantUML, relative to the source sent to PlantUML, into a line of the diagram source.
   * If the line cannot be translated, the error won't have a location (but the message still contains the line reported by PlantUML).
   */
  static DiagramException locate(DiagramException e, String source, List<Integer> sourceLines) {
    if (e.getLine() == null) {
      return e;
    }
    int index = e.getLine() - 1;
    // PlantUML reports a line relative to the diagram block, we don't know which block failed when there are several
    if (START_LINE_RX.matcher(source).results().count() == 1 && index >= 0 && index < sourceLines.size() && sourceLines.get(index) > 0) {
      return DiagramException.withLine(e.getReason(), sourceLines.get(index));
    }
    return new DiagramException(e.getMessage(), e);
  }

  private static int countLineBreaks(String text) {
    // same definition as BufferedReader#readLine: \n, \r or \r\n
    return (int) LINE_BREAK_RX.matcher(text).results().count();
  }

  static String withDelimiter(String source) {
    String result;
    if (source.startsWith("@start")) {
      result = source;
    } else {
      StringBuilder plantUmlSource = new StringBuilder();
      plantUmlSource.append("@startuml\n");
      plantUmlSource.append(source);
      if (!source.endsWith("\n")) {
        plantUmlSource.append("\n");
      }
      plantUmlSource.append("@enduml");
      result = plantUmlSource.toString();
    }
    return result;
  }

  static String sanitize(String input, SafeMode safeMode) throws IOException {
    return sanitize(input, safeMode, Collections.emptySet());
  }

  static String sanitize(String input, SafeMode safeMode, Collection<Pattern> includeWhitelist) throws IOException {
    return sanitize(input, safeMode, includeWhitelist, new ArrayList<>());
  }

  /**
   * @param sourceLines receives, for each line of the result, the line in the input (1-based) it comes from
   */
  static String sanitize(String input, SafeMode safeMode, Collection<Pattern> includeWhitelist, List<Integer> sourceLines) throws IOException {
    if (safeMode == SafeMode.UNSAFE) {
      int lineCount = countLineBreaks(input) + 1;
      for (int lineNumber = 1; lineNumber <= lineCount; lineNumber++) {
        sourceLines.add(lineNumber);
      }
      return input;
    }
    try (BufferedReader reader = new BufferedReader(new StringReader(input))) {
      StringBuilder sb = new StringBuilder();
      String line = reader.readLine();
      int lineNumber = 1;
      while (line != null) {
        int length = sb.length();
        ignoreInclude(line, sb, safeMode, includeWhitelist);
        // an include can be replaced by several lines (C4 library) or removed
        long addedLines = sb.chars().skip(length).filter(c -> c == '\n').count();
        for (int i = 0; i < addedLines; i++) {
          sourceLines.add(lineNumber);
        }
        line = reader.readLine();
        lineNumber++;
      }
      return sb.toString();
    }
  }

  private static void ignoreInclude(String line, StringBuilder sb, SafeMode safeMode, Collection<Pattern> includeWhitelist) {
    Matcher matcher = INCLUDE_RX.matcher(line);
    if (matcher.matches()) {
      String include = matcher.group("path").trim();
      Matcher stdlibPathMatcher = STDLIB_PATH_RX.matcher(include);
      if (stdlibPathMatcher.matches()) {
        String prefix = stdlibPathMatcher.group(1).toLowerCase();
        if (STDLIB.contains(prefix)) {
          sb.append(line).append("\n");
        }
      } else {
        if (include.toLowerCase().contains("c4.puml")) {
          sb.append(c4).append("\n");
        } else if (include.toLowerCase().contains("c4_component.puml")) {
          sb.append(c4Component).append("\n");
        } else if (include.toLowerCase().contains("c4_container.puml")) {
          sb.append(c4Container).append("\n");
        } else if (include.toLowerCase().contains("c4_context.puml")) {
          sb.append(c4Context).append("\n");
        } else if (include.toLowerCase().contains("c4_deployment.puml")) {
          sb.append(c4Deployment).append("\n");
        } else if (include.toLowerCase().contains("c4_dynamic.puml")) {
          sb.append(c4Dynamic).append("\n");
        } else if (include.toLowerCase().contains("c4_sequence.puml")) {
          sb.append(c4Sequence).append("\n");
        } else if (safeMode.value < SafeMode.SECURE.value) {
          if (!include.startsWith("<") // includes starting with < must only come from stdlib
            && !include.startsWith("/") && !include.startsWith("\\") // no absolute paths,
            && !include.startsWith("http://") && !include.startsWith("https://") // no URLs
            // no path walking
            && !include.startsWith("../") && !include.contains("/../") && !include.endsWith("/..")
            && !include.startsWith("..\\") && !include.contains("\\..\\") && !include.endsWith("\\..")
            && !include.contains("/..\\") && !include.contains("\\../")) {
            // PlantUML's safety checking will suffice as it will only allow files directly in the include path

            // Note: we are relying on the PlantUML include checking algorithm:
            // * See ImportedFiles#executeInclude and ImportedFiles#executeIncludesub
            // * !importsub does not work with URLs or the standard library
            // * Imports that start with `http://` or `https://` are resolved from the URL, that is generally
            //   unsafe unless you can trust the source of the URL, thus we do not permit here.
            // * Imports wrapped in `<` and `>` are resolved only from the standard library and thus should be
            //   a fixed set guarded by `/stdlib/${name}-abx.repx` resources on the classpath, in any case we
            //   ignore stdlib import validation here
            // * Absolute imports could refer to any file, so we exclude those, though FileWithSuffix#fileOk()
            //   should restrict accessible files to only those "approved"
            // * We only auto-permit "search path" includes that do not attempt search path escaping with `..`
            // * The import or importsub that we auto-permit will result in a call to ImportedFiles.getFile(...)
            // * That will iterate the "plantuml.include.path" (note PlantUML is not well designed for embedding
            //   on this property as the ImportedFiles#INCLUDE_PATH is initialized once on classloading)
            // * At this point, if the INCLUDE_PATH included say `/example` and the include was `foo/bar.puml`
            //   and there is a file `/example/foo/bar.puml` then that would stop the search with an `AFileRegular`
            //   instance. HOWEVER, the return value of ImportedFiles#getFile is guarded by ImportedFiles#isAllowed
            // * ImportedFiles#isAllowed will only permit AFile instances with the AFile#getSystemFolder() being
            //   contained in ImportedFiles#INCLUDE_PATH so as AFileRegular#getSystemFolder() always returned the
            //   parent folder of the file and include of `foo/bar.puml` found on an include path of `/example`
            //   resolving to `/example/foo/bar.puml` will have a system folder of `/example/foo` which is not
            //   one of the folders whitelisted in the include path and thus the include will be resolved as not-found
            //
            // Effectively only imports that are immediate children of the folders listed in "plantuml.include.path"
            // are eligible for include (unless OptionFlags.ALLOW_INCLUDE has been set to true)
            sb.append(line).append("\n");
          } else if (includeWhitelist.stream().anyMatch(p -> p.matcher(include).matches())) {
            sb.append(line).append("\n");
          }
        }
      }
    } else {
      sb.append(line).append("\n");
    }
  }

  private static String read(String resource) {
    InputStream input = Thread.currentThread().getContextClassLoader().getResourceAsStream(resource);
    try {
      if (input == null) {
        throw new IOException("Unable to get resource: " + resource);
      }
      try (BufferedReader buffer = new BufferedReader(new InputStreamReader(input))) {
        return buffer.lines().collect(Collectors.joining("\n"));
      }
    } catch (IOException e) {
      throw new RuntimeException("Unable to initialize the C4 PlantUML service", e);
    }
  }

  /**
   * Try to find a ditaa context from a PlantUML source.
   *
   * @param source PlantUML source
   * @return a {@link DitaaContext} or null if not found
   */
  static DitaaContext findDitaaContext(String source) {
    if (source.contains("@startditaa") && source.contains("@endditaa")) {
      Matcher ditaablockMatcher = STARTDITAA_BLOCK_RX.matcher(source);
      if (ditaablockMatcher.find()) {
        String ditaaOptions = ditaablockMatcher.group("opts");
        String ditaaSource = ditaablockMatcher.group("source");
        return new DitaaContext(ditaaSource, ditaaOptions);
      }
    } else {
      Matcher ditaaMatcher = DITAA_KEYWORD_BOCK_RX.matcher(source);
      if (ditaaMatcher.find()) {
        String ditaaOptions = ditaaMatcher.group("opts");
        String ditaaSource = ditaaMatcher.group("source");
        return new DitaaContext(ditaaSource, ditaaOptions);
      }
    }
    return null;
  }
}
