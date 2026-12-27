package io.kroki.server.service;

import io.kroki.server.DownloadPlantumlNativeImage;
import io.kroki.server.action.DitaaContext;
import io.kroki.server.error.BadRequestException;
import io.kroki.server.error.DiagramException;
import io.kroki.server.format.FileFormat;
import io.kroki.server.security.SafeMode;
import io.vertx.core.Vertx;
import io.vertx.core.json.JsonObject;
import io.vertx.junit5.Checkpoint;
import io.vertx.junit5.VertxExtension;
import io.vertx.junit5.VertxTestContext;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URISyntaxException;
import java.nio.file.Paths;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(VertxExtension.class)
@EnabledOnOs(value = {OS.LINUX, OS.MAC}, architectures = {"amd64", "arm64"})
public class PlantumlServiceTest {

  private static PlantumlCommand plantumlCommand = null;

  @BeforeAll
  @Timeout(60)
  static void prepare(VertxTestContext context, Vertx vertx) {
    Checkpoint checkpoint = context.checkpoint();
    DownloadPlantumlNativeImage.download(vertx).onComplete(event -> {
      if (event.failed()) {
        context.failNow(event.cause());
        return;
      }
      String plantumlBinPath = event.result();
      JsonObject options = new JsonObject();
      options.put("KROKI_PLANTUML_BIN_PATH", plantumlBinPath);
      plantumlCommand = new PlantumlCommand(SafeMode.SECURE, options);
      checkpoint.flag();
    });
  }

  @Test
  void should_return_a_syntax_error_exception() {
    String diagram = "@startuml\nBob\\->Alice hello\n@enduml";
    assertThatThrownBy(() -> plantumlCommand.convert(diagram, FileFormat.SVG, new JsonObject()))
      .isInstanceOf(BadRequestException.class)
      .hasMessageStartingWith("Syntax Error? (Assumed diagram type: sequence) (line: 1)");
  }

  @Test
  void should_report_the_line_of_a_syntax_error_without_delimiters() throws IOException {
    DiagramException error = convertError("Bob->Alice\nBob\\->Alice hello", SafeMode.SECURE, null);
    assertThat(error.getLine()).isEqualTo(2);
    assertThat(error.getReason()).isEqualTo("Syntax Error? (Assumed diagram type: sequence)");
    assertThat(error.getMessage()).isEqualTo("Syntax Error? (Assumed diagram type: sequence) (line: 2)");
  }

  @Test
  void should_report_the_line_of_a_syntax_error_with_delimiters() throws IOException {
    DiagramException error = convertError("@startuml\nBob->Alice\nBob\\->Alice hello\n@enduml", SafeMode.SECURE, null);
    assertThat(error.getLine()).isEqualTo(3);
  }

  @Test
  void should_report_the_line_of_a_syntax_error_with_leading_blank_lines() throws IOException {
    DiagramException error = convertError("\n  \n@startuml\nBob\\->Alice hello\n@enduml", SafeMode.SECURE, null);
    assertThat(error.getLine()).isEqualTo(4);
  }

  @Test
  void should_report_the_line_of_a_syntax_error_with_crlf_in_unsafe_mode() throws IOException {
    DiagramException error = convertError("@startuml\r\nBob->Alice\r\nBob\\->Alice hello\r\n@enduml", SafeMode.UNSAFE, null);
    assertThat(error.getLine()).isEqualTo(3);
  }

  @Test
  void should_report_the_line_of_a_syntax_error_with_a_theme() throws IOException {
    DiagramException error = convertError("Bob->Alice\nBob\\->Alice hello", SafeMode.SECURE, "cerulean");
    assertThat(error.getLine()).isEqualTo(2);
  }

  @Test
  void should_report_the_line_of_a_syntax_error_after_an_inlined_include() throws IOException {
    DiagramException error = convertError("!include C4_Container.puml\nPerson(a, \"A\")\nfoo bar baz(", SafeMode.SECURE, null);
    assertThat(error.getLine()).isEqualTo(3);
  }

  @Test
  void should_report_the_line_of_a_syntax_error_after_a_removed_include() throws IOException {
    DiagramException error = convertError("!include /etc/password\nBob\\->Alice hello", SafeMode.SECURE, null);
    assertThat(error.getLine()).isEqualTo(2);
  }

  @Test
  void should_not_report_the_line_of_a_syntax_error_when_there_are_several_diagrams() throws IOException {
    DiagramException error = convertError("@startuml\nBob->Alice\n@enduml\n@startuml\nBob\\->Alice hello\n@enduml", SafeMode.SECURE, null);
    assertThat(error.getLine()).isNull();
    assertThat(error.getMessage()).isEqualTo("Syntax Error? (Assumed diagram type: sequence) (line: 1)");
  }

  private static DiagramException convertError(String diagram, SafeMode safeMode, String theme) throws IOException {
    List<Integer> sourceLines = new ArrayList<>();
    String source = Plantuml.withTheme(Plantuml.prepare(diagram, safeMode, Collections.emptySet(), sourceLines), theme, sourceLines);
    try {
      plantumlCommand.convert(source, FileFormat.SVG, new JsonObject());
    } catch (DiagramException e) {
      return Plantuml.locate(e, source, sourceLines);
    } catch (InterruptedException e) {
      throw new IllegalStateException(e);
    }
    throw new AssertionError("Expected a diagram error");
  }

  @Test
  void should_return_a_diagram() throws IOException, InterruptedException {
    String diagram = "@startuml\nBob->Alice:hello\n@enduml";
    byte[] convert = plantumlCommand.convert(diagram, FileFormat.SVG, new JsonObject());
    assertThat(convert).isNotEmpty();
  }

  @Test
  void should_preserve_archimate_stdlib_include() throws IOException, InterruptedException {
    String diagram = "@startuml\n" +
      "!include <archimate/Archimate>\n" +
      "\n" +
      "title Archimate Sample - Internet Browser\n" +
      "\n" +
      "' Elements\n" +
      "Business_Object(businessObject, \"A Business Object\")\n" +
      "Business_Process(someBusinessProcess,\"Some Business Process\")\n" +
      "Business_Service(itSupportService, \"IT Support for Business (Application Service)\")\n" +
      "\n" +
      "Application_DataObject(dataObject, \"Web Page Data \\n 'on the fly'\")\n" +
      "Application_Function(webpageBehaviour, \"Web page behaviour\")\n" +
      "Application_Component(ActivePartWebPage, \"Active Part of the web page \\n 'on the fly'\")\n" +
      "\n" +
      "Technology_Artifact(inMemoryItem,\"in memory / 'on the fly' html/javascript\")\n" +
      "Technology_Service(internetBrowser, \"Internet Browser Generic & Plugin\")\n" +
      "Technology_Service(internetBrowserPlugin, \"Some Internet Browser Plugin\")\n" +
      "Technology_Service(webServer, \"Some web server\")\n" +
      "\n" +
      "'Relationships\n" +
      "Rel_Flow_Left(someBusinessProcess, businessObject, \"\")\n" +
      "Rel_Serving_Up(itSupportService, someBusinessProcess, \"\")\n" +
      "Rel_Specialization_Up(webpageBehaviour, itSupportService, \"\")\n" +
      "Rel_Flow_Right(dataObject, webpageBehaviour, \"\")\n" +
      "Rel_Specialization_Up(dataObject, businessObject, \"\")\n" +
      "Rel_Assignment_Left(ActivePartWebPage, webpageBehaviour, \"\")\n" +
      "Rel_Specialization_Up(inMemoryItem, dataObject, \"\")\n" +
      "Rel_Realization_Up(inMemoryItem, ActivePartWebPage, \"\")\n" +
      "Rel_Specialization_Right(inMemoryItem,internetBrowser, \"\")\n" +
      "Rel_Serving_Up(internetBrowser, webpageBehaviour, \"\")\n" +
      "Rel_Serving_Up(internetBrowserPlugin, webpageBehaviour, \"\")\n" +
      "Rel_Aggregation_Right(internetBrowser, internetBrowserPlugin, \"\")\n" +
      "Rel_Access_Up(webServer, inMemoryItem, \"\")\n" +
      "Rel_Serving_Up(webServer, internetBrowser, \"\")\n" +
      "@enduml";
    byte[] convert = plantumlCommand.convert(Plantuml.sanitize(diagram, SafeMode.SAFE), FileFormat.SVG, new JsonObject());
    assertThat(convert).isNotEmpty();
  }

  @Test
  void should_preserve_elastic_stdlib_include() throws IOException, InterruptedException {
    String diagram = "@startuml\n" +
      "!include <elastic/common>\n" +
      "!include <elastic/elasticsearch/elasticsearch>\n" +
      "!include <elastic/logstash/logstash>\n" +
      "!include <elastic/kibana/kibana>\n" +
      "\n" +
      "ELASTICSEARCH(ElasticSearch, \"Search and Analyze\",database)\n" +
      "LOGSTASH(Logstash, \"Parse and Transform\",node)\n" +
      "KIBANA(Kibana, \"Visualize\",agent) \n" +
      "\n" +
      "Logstash -right-> ElasticSearch: Transformed Data\n" +
      "ElasticSearch -right-> Kibana: Data to View\n" +
      "@enduml";
    byte[] convert = plantumlCommand.convert(Plantuml.sanitize(diagram, SafeMode.SAFE), FileFormat.SVG, new JsonObject());
    assertThat(convert).isNotEmpty();
  }

  @Test
  void should_preserve_logos_stdlib_include() throws IOException, InterruptedException {
    String diagram = "@startuml\n" +
      "!include <logos/kafka>\n" +
      "!include <logos/cassandra>\n" +
      "!include <logos/flask>\n" +
      "!include <logos/kotlin>\n" +
      "\n" +
      "title Gil Barbara's logos example\n" +
      "\n" +
      "skinparam monochrome true\n" +
      "\n" +
      "rectangle \"<$flask>\\nwebapp\" as webapp\n" +
      "queue \"<$kafka>\" as kafka\n" +
      "rectangle \"<$kotlin>\\ndaemon\" as daemon\n" +
      "database \"<$cassandra>\" as cassandra\n" +
      "\n" +
      "webapp -> kafka\n" +
      "kafka -> daemon\n" +
      "daemon --> cassandra\n" +
      "@enduml";
    byte[] convert = plantumlCommand.convert(Plantuml.sanitize(diagram, SafeMode.SAFE), FileFormat.SVG, new JsonObject());
    assertThat(convert).isNotEmpty();
  }

  @Test
  void should_preserve_stdlib_include() throws IOException, InterruptedException {
    String diagram = "@startuml\n" +
      "!include <azure/AzureRaw>\n" +
      "!include <azure/Databases/AzureCosmosDb>\n" +
      "!include <azure/Compute/AzureFunction>\n" +
      "\n" +
      "component \"<color:red><$AzureFunction></color>\" as myFunction\n" +
      "database \"<color:#0072C6><$AzureCosmosDb></color>\" as myCosmosDb\n" +
      "rectangle \"<color:AZURE_SYMBOL_COLOR><$AzureCosmosDb></color>\" as mySecondCosmosDb\n" +
      "AzureFunction(mySecondFunction, \"Stream Processing\", \"Consumption\")\n" +
      "\n" +
      "myFunction --> myCosmosDb\n" +
      "mySecondFunction --> mySecondCosmosDb\n" +
      "@enduml";
    byte[] convert = plantumlCommand.convert(Plantuml.sanitize(diagram, SafeMode.SECURE), FileFormat.SVG, new JsonObject());
    assertThat(convert).isNotEmpty();
  }

  @Test
  void should_remove_invalid_lib_include() throws IOException {
    String diagram = "@startuml\n" +
      "!include <foo/AzureRaw>\n" +
      "!include <foo/azure>\n" +
      "!include <azure>\n" +
      "!include <azure\n" +
      "!include </azure\n" +
      "@enduml";
    String result = Plantuml.sanitize(diagram, SafeMode.SECURE);
    assertThat(result).isEqualTo("@startuml\n@enduml\n");
  }

  @Test
  void should_preserve_valid_lib_include() throws IOException {
    String diagram = "@startuml\n" +
      "!include <aws/common>\n" +
      "!include <awslib/Database/Aurora.puml>\n" +
      "!include <azure/AzureCommon.puml>\n" +
      "!include <c4/C4.puml>\n" +
      "!include <classy/core>\n" +
      "!include <cloudinsight/kafka>\n" +
      "!include <cloudogu/tools/docker>\n" +
      "!include <DomainStory/domainStory>\n" +
      "!include <kubernetes/k8s-sprites-unlabeled-25pct>\n" +
      "!include <material/folder_move>\n" +
      "!include <office/Servers/database_server>\n" +
      "!include <osa/ai.puml>\n" +
      "!include <tupadr3/common>\n" +
      "!include <archimate/Archimate>\n" +
      "!include <awslib10/AWSCommon>\n" +
      "!include <awslib14/AWSCommon>\n" +
      "!include <bootstrap1.12.1/bootstrap>\n" +
      "!include <bootstrap1.13.1/bootstrap>\n" +
      "!include <classy-c4/person>\n" +
      "!include <edgy/edgy>\n" +
      "!include <eip/EIP-PlantUML>\n" +
      "!include <elastic/common>\n" +
      "!include <gcp/GCPCommon>\n" +
      "!include <k8s/Simplified>\n" +
      "!include <logos/100tb>\n" +
      "!include <material2.1.19/account>\n" +
      "!include <material7.4.47/material>\n" +
      "!include <osa2/Common>\n" +
      "@enduml";
    String result = Plantuml.sanitize(diagram, SafeMode.SECURE);
    assertThat(result).isEqualTo(diagram + "\n");
  }

  @Test
  void should_sanitize_include_url() throws IOException {
    String diagram = "@startuml\n" +
      "!include https://foo.bar\n" +
      "  !includeurl   https://foo.bar\n" +
      "@enduml";
    String result = Plantuml.sanitize(diagram, SafeMode.SECURE);
    assertThat(result).isEqualTo("@startuml\n@enduml\n");
  }

  @Test
  void should_sanitize_include_to_local_file() throws IOException {
    String diagram = "@startuml\n" +
      "!include /etc/password\n" +
      "@enduml";
    String result = Plantuml.sanitize(diagram, SafeMode.SECURE);
    assertThat(result).isEqualTo("@startuml\n@enduml\n");
  }

  @Test
  void should_sanitize_include_to_local_file_even_if_whitelisted_when_secure_mode_secure() throws IOException {
    String diagram = "@startuml\n" +
      "!include /etc/password\n" +
      "@enduml";
    String result = Plantuml.sanitize(diagram, SafeMode.SECURE, Collections.singletonList(Pattern.compile("/etc/password")));
    assertThat(result).isEqualTo("@startuml\n@enduml\n");
  }

  @Test
  void should_preserve_include_to_local_file_if_whitelisted_and_secure_mode_safe_or_unsafe() throws IOException {
    String diagram = "@startuml\n" +
      "!include    /etc/password    # comment \n" +
      "@enduml\n";
    String result = Plantuml.sanitize(diagram, SafeMode.SAFE, Collections.singletonList(Pattern.compile("/etc/password")));
    assertThat(result).isEqualTo(diagram);
  }

  @Test
  void should_include_index_in_regular_expression() throws IOException {
    String diagram = "@startuml\n" +
      "!include    /etc/password!1    # comment \n" +
      "@enduml\n";
    String result = Plantuml.sanitize(diagram, SafeMode.SAFE, Collections.singletonList(Pattern.compile("/etc/password!1")));
    assertThat(result).isEqualTo(diagram);
  }

  @Test
  void should_extract_path_without_comment() {
    Matcher matcher = Plantuml.INCLUDE_RX.matcher("!include   /etc/password!1   # comment");
    assertThat(matcher.matches()).isTrue();
    assertThat(matcher.group("path")).isEqualTo("/etc/password!1");
  }

  @Test
  void should_extract_path_with_escaped_spaces() {
    Matcher matcher = Plantuml.INCLUDE_RX.matcher("!include /etc/path\\ with\\ spaces/file # comment");
    assertThat(matcher.matches()).isTrue();
    assertThat(matcher.group("path")).isEqualTo("/etc/path\\ with\\ spaces/file");
  }

  @Test
  void should_extract_remote_path_from_include() {
    Matcher matcher = Plantuml.INCLUDE_RX.matcher("!include https://foo.bar");
    assertThat(matcher.matches()).isTrue();
    assertThat(matcher.group("path")).isEqualTo("https://foo.bar");
  }

  @Test
  void should_extract_remote_path_from_includeurl_with_spaces_before_after() {
    Matcher matcher = Plantuml.INCLUDE_RX.matcher("  !includeurl   https://foo.bar");
    assertThat(matcher.matches()).isTrue();
    assertThat(matcher.group("path")).isEqualTo("https://foo.bar");
  }

  @Test
  void should_preserve_include_with_comment_to_local_file_if_whitelisted_and_secure_mode_safe_or_unsafe() throws IOException {
    String diagram = "@startuml\n" +
      "!include   /etc/password   # comment \n" +
      "@enduml\n";
    String result = Plantuml.sanitize(diagram, SafeMode.SAFE, Collections.singletonList(Pattern.compile("/etc/password")));
    assertThat(result).isEqualTo(diagram);
  }

  @Test
  void should_sanitize_include_to_local_file2() throws IOException {
    String diagram = "@startuml\n" +
      "!include /etc/password #<aws/common>\n" +
      "@enduml";
    String result = Plantuml.sanitize(diagram, SafeMode.SECURE);
    assertThat(result).isEqualTo("@startuml\n@enduml\n");
  }

  @Test
  void should_not_sanitize_include_in_unsafe_mode() throws IOException {
    String diagram = "@startuml\n" +
      "!include /foo/bar\n" +
      "!include bar\n" +
      "!include <foo/Bar>\n" +
      "!include https://foo.bar\n" +
      "  !includeurl   https://foo.bar\n" +
      "@enduml";
    String result = Plantuml.sanitize(diagram, SafeMode.UNSAFE);
    assertThat(result).isEqualTo(diagram);
  }

  @Test
  void should_not_sanitize_include_for_search_path_includes_in_safe_mode() throws IOException {
    String diagram = "@startuml\n" +
      "!include bar\n" +
      "!include foo!1\n" +
      "!includesub fooBar!BASIC\n" +
      "@enduml";
    String result = Plantuml.sanitize(diagram, SafeMode.SAFE);
    assertThat(result.trim()).isEqualTo(diagram);
  }

  @Test
  void should_not_include_local_file() {
    String diagram = "@startuml\n" +
      "!include /etc/password\n" +
      "@enduml";
    assertThatThrownBy(() -> plantumlCommand.convert(diagram, FileFormat.SVG, new JsonObject()))
      .hasMessage("cannot include /etc/password (line: 1)");
  }

  @Test
  void should_return_an_ascii_text_diagram() throws IOException, InterruptedException {
    String diagram = "@startuml\nBob->Alice:hello\n@enduml";
    byte[] convert = plantumlCommand.convert(diagram, FileFormat.TXT, new JsonObject());
    SnapshotAssert.assertThat(new String(convert)).matchesSnapshot("hello.expected.txt");
  }

  @Test
  void should_return_an_unicode_text_diagram() throws IOException, InterruptedException {
    String diagram = "@startuml\nBob->Alice:hello\n@enduml";
    byte[] convert = plantumlCommand.convert(diagram, FileFormat.UTXT, new JsonObject());
    SnapshotAssert.assertThat(new String(convert)).matchesSnapshot("hello.expected.utxt");
  }

  @Test
  void should_return_empty_whitelist_when_config_empty() {
    Map<String, Object> config = new HashMap<>();
    List<Pattern> patterns = Plantuml.parseIncludeWhitelist(new JsonObject(config));
    assertThat(patterns).isEmpty();
  }

  @Test
  void should_return_empty_list_when_whitelist_file_empty() throws URISyntaxException {
    Map<String, Object> config = new HashMap<>();
    config.put("KROKI_PLANTUML_INCLUDE_WHITELIST", Paths.get(PlantumlServiceTest.class.getResource("/whitelist_empty.txt").toURI()).toString());
    List<Pattern> patterns = Plantuml.parseIncludeWhitelist(new JsonObject(config));
    assertThat(patterns).isEmpty();
  }

  @Test
  void should_return_empty_list_when_file_does_not_exist() {
    Map<String, Object> config = new HashMap<>();
    config.put("KROKI_PLANTUML_INCLUDE_WHITELIST", "missing.txt");
    List<Pattern> patterns = Plantuml.parseIncludeWhitelist(new JsonObject(config));
    assertThat(patterns).isEmpty();
  }

  @Test
  void should_ignore_invalid_regex_from_whitelist_file() throws URISyntaxException {
    Map<String, Object> config = new HashMap<>();
    config.put("KROKI_PLANTUML_INCLUDE_WHITELIST", Paths.get(PlantumlServiceTest.class.getResource("/whitelist_invalid.txt").toURI()).toString());
    List<Pattern> patterns = Plantuml.parseIncludeWhitelist(new JsonObject(config));
    assertThat(patterns).isEmpty();
  }

  @Test
  void should_ignore_invalid_regex_from_whitelist_file_but_continue() throws URISyntaxException {
    Map<String, Object> config = new HashMap<>();
    config.put("KROKI_PLANTUML_INCLUDE_WHITELIST", Paths.get(PlantumlServiceTest.class.getResource("/whitelist_mixed.txt").toURI()).toString());
    List<Pattern> patterns = Plantuml.parseIncludeWhitelist(new JsonObject(config));
    assertThat(patterns)
      .extractingResultOf("pattern", String.class)
      .containsExactly("\\/valid\\/regex");
  }

  @Test
  void should_ignore_empty_lines_from_whitelist_file_but_continue() throws URISyntaxException {
    Map<String, Object> config = new HashMap<>();
    config.put("KROKI_PLANTUML_INCLUDE_WHITELIST", Paths.get(PlantumlServiceTest.class.getResource("/whitelist_empty_lines.txt").toURI()).toString());
    List<Pattern> patterns = Plantuml.parseIncludeWhitelist(new JsonObject(config));
    assertThat(patterns)
      .extractingResultOf("pattern", String.class)
      .containsExactly("/path/to/includes", "/other/includes");
  }

  @Test
  void should_return_valid_regexp_from_whitelist_file() throws URISyntaxException {
    Map<String, Object> config = new HashMap<>();
    config.put("KROKI_PLANTUML_INCLUDE_WHITELIST", Paths.get(PlantumlServiceTest.class.getResource("/whitelist_valid.txt").toURI()).toString());
    List<Pattern> patterns = Plantuml.parseIncludeWhitelist(new JsonObject(config));
    assertThat(patterns)
      .extractingResultOf("pattern", String.class)
      .containsExactly("https:\\/\\/kroki\\.io\\/includes");
  }

  @Test
  void should_ignore_invalid_number_in_whitelist_environment_variable() {
    Map<String, Object> config = new HashMap<>();
    config.put("KROKI_PLANTUML_INCLUDE_WHITELIST_00", "/path/to/includes");
    List<Pattern> patterns = Plantuml.parseIncludeWhitelist(new JsonObject(config));
    assertThat(patterns).isEmpty();
  }

  @Test
  void should_add_valid_regex_from_whitelist_environment_variable() {
    Map<String, Object> config = new HashMap<>();
    config.put("KROKI_PLANTUML_INCLUDE_WHITELIST_0", "/path/to/includes");
    List<Pattern> patterns = Plantuml.parseIncludeWhitelist(new JsonObject(config));
    assertThat(patterns)
      .extractingResultOf("pattern", String.class)
      .containsExactly("/path/to/includes");
  }

  @Test
  void should_stop_when_index_missing_in_whitelist_environment_variables() {
    Map<String, Object> config = new HashMap<>();
    config.put("KROKI_PLANTUML_INCLUDE_WHITELIST_0", "/path/to/includes");
    // index 1 is missing
    config.put("KROKI_PLANTUML_INCLUDE_WHITELIST_2", "/another/path");
    List<Pattern> patterns = Plantuml.parseIncludeWhitelist(new JsonObject(config));
    assertThat(patterns)
      .extractingResultOf("pattern", String.class)
      .containsExactly("/path/to/includes");
  }

  @Test
  void should_iterate_on_whitelist_environment_variables() {
    Map<String, Object> config = new HashMap<>();
    config.put("KROKI_PLANTUML_INCLUDE_WHITELIST_0", "/path1");
    config.put("KROKI_PLANTUML_INCLUDE_WHITELIST_1", "/path2");
    config.put("KROKI_PLANTUML_INCLUDE_WHITELIST_2", "/path3");
    List<Pattern> patterns = Plantuml.parseIncludeWhitelist(new JsonObject(config));
    assertThat(patterns)
      .extractingResultOf("pattern", String.class)
      .containsExactly("/path1", "/path2", "/path3");
  }

  @Test
  void should_ignore_invalid_regex_on_whitelist_environment_variables() {
    Map<String, Object> config = new HashMap<>();
    config.put("KROKI_PLANTUML_INCLUDE_WHITELIST_0", "/path1");
    config.put("KROKI_PLANTUML_INCLUDE_WHITELIST_1", "this\\is\\an\\invalid\\regular\\/expression");
    config.put("KROKI_PLANTUML_INCLUDE_WHITELIST_2", "/path3");
    List<Pattern> patterns = Plantuml.parseIncludeWhitelist(new JsonObject(config));
    assertThat(patterns)
      .extractingResultOf("pattern", String.class)
      .containsExactly("/path1", "/path3");
  }

  @Test
  void should_trim_regex_on_whitelist_environment_variables() {
    Map<String, Object> config = new HashMap<>();
    config.put("KROKI_PLANTUML_INCLUDE_WHITELIST_0", "/path1  ");
    config.put("KROKI_PLANTUML_INCLUDE_WHITELIST_1", "  /path2 ");
    config.put("KROKI_PLANTUML_INCLUDE_WHITELIST_2", "\t/path3\n");
    List<Pattern> patterns = Plantuml.parseIncludeWhitelist(new JsonObject(config));
    assertThat(patterns)
      .extractingResultOf("pattern", String.class)
      .containsExactly("/path1", "/path2", "/path3");
  }

  @ParameterizedTest
  @ValueSource(strings = {
    "@startuml\nditaa -> hello\n@enduml",
    "@startuml\n@starditaa->@endditaa\n@enduml",
    "@startuml\n[@startditaa->@endditaa\n@enduml",
    "@startuml\nBob->Alice: \\\nditaa\nFoo->Bar\n@enduml",
  })
  void should_not_find_ditaa_context(String input) {
    DitaaContext ditaaContext = Plantuml.findDitaaContext(input);
    assertThat(ditaaContext).isNull();
  }

  @Test
  void should_find_ditaa_context_with_ditaa_keyword() {
    DitaaContext ditaaContext = Plantuml.findDitaaContext("@startuml\n" +
      "ditaa\n" +
      "    Input                           Output\n" +
      "\n" +
      "+-----------+                     +----------+\n" +
      "|  Client   |=------------------->| Kroki.io |\n" +
      "+-----------+                     +----------+\n" +
      "@enduml");
    assertThat(ditaaContext).isNotNull();
    assertThat(ditaaContext.getOptions()).isNull();
    assertThat(ditaaContext.getSource()).isEqualTo("    Input                           Output\n" +
      "\n" +
      "+-----------+                     +----------+\n" +
      "|  Client   |=------------------->| Kroki.io |\n" +
      "+-----------+                     +----------+\n"
    );
  }

  @Test
  void should_find_ditaa_context_with_ditaa_keyword_empty_opts() {
    DitaaContext ditaaContext = Plantuml.findDitaaContext("@startuml\n" +
      "ditaa()\n" +
      "    Input                           Output\n" +
      "\n" +
      "+-----------+                     +----------+\n" +
      "|  Client   |=------------------->| Kroki.io |\n" +
      "+-----------+                     +----------+\n" +
      "@enduml");
    assertThat(ditaaContext).isNotNull();
    assertThat(ditaaContext.getOptions()).isEqualTo("");
    assertThat(ditaaContext.getSource()).isEqualTo("    Input                           Output\n" +
      "\n" +
      "+-----------+                     +----------+\n" +
      "|  Client   |=------------------->| Kroki.io |\n" +
      "+-----------+                     +----------+\n"
    );
  }

  @Test
  void should_find_ditaa_context_with_ditaa_keyword_opts() {
    DitaaContext ditaaContext = Plantuml.findDitaaContext("@startuml\n" +
      "ditaa(--no-shadows, scale=0.7)\n" +
      "    Input                           Output\n" +
      "\n" +
      "+-----------+                     +----------+\n" +
      "|  Client   |=------------------->| Kroki.io |\n" +
      "+-----------+                     +----------+\n" +
      "@enduml");
    assertThat(ditaaContext).isNotNull();
    assertThat(ditaaContext.getOptions()).isEqualTo("--no-shadows, scale=0.7");
    assertThat(ditaaContext.getSource()).isEqualTo("    Input                           Output\n" +
      "\n" +
      "+-----------+                     +----------+\n" +
      "|  Client   |=------------------->| Kroki.io |\n" +
      "+-----------+                     +----------+\n"
    );
  }

  @Test
  void should_find_ditaa_context_with_startditaa_opts() {
    DitaaContext ditaaContext = Plantuml.findDitaaContext("@startditaa -E\n" +
      "    Input                           Output\n" +
      "\n" +
      "+-----------+                     +----------+\n" +
      "|  Client   |=------------------->| Kroki.io |\n" +
      "+-----------+                     +----------+\n" +
      "@endditaa");
    assertThat(ditaaContext).isNotNull();
    assertThat(ditaaContext.getOptions()).isEqualTo(" -E");
    assertThat(ditaaContext.getSource()).isEqualTo("    Input                           Output\n" +
      "\n" +
      "+-----------+                     +----------+\n" +
      "|  Client   |=------------------->| Kroki.io |\n" +
      "+-----------+                     +----------+\n"
    );
  }

  @ParameterizedTest
  @ValueSource(strings = {" -E -S", " -E ", " < --no-shadows, scale=0.7"})
  void should_find_ditaa_context_with_several_startditaa_opts(String options) {
    DitaaContext ditaaContext = Plantuml.findDitaaContext("@startditaa" + options + "\n" +
      "+-----------+\n" +
      "@endditaa");
    assertThat(ditaaContext).isNotNull();
    assertThat(ditaaContext.getOptions()).isEqualTo(options);
    assertThat(ditaaContext.getSource()).isEqualTo("+-----------+\n");
  }

  @Test
  void should_parse_ditaa_options() {
    assertThat(DitaaCommand.parseOptions(null)).isEmpty();
    assertThat(DitaaCommand.parseOptions("")).isEmpty();
    assertThat(DitaaCommand.parseOptions(" -A -E -r -S -T").fieldNames())
      .containsExactlyInAnyOrder("no-antialias", "no-separation", "round-corners", "no-shadows", "transparent");
    assertThat(DitaaCommand.parseOptions(" < --no-antialias,--no-separation, --round-corners --no-shadows,--transparent").fieldNames())
      .containsExactlyInAnyOrder("no-antialias", "no-separation", "round-corners", "no-shadows", "transparent");
    assertThat(DitaaCommand.parseOptions("--no-shadows, scale=0.7"))
      .isEqualTo(new JsonObject().put("no-shadows", "").put("scale", "0.7"));
  }

  @Test
  void should_ignore_unknown_ditaa_options() {
    assertThat(DitaaCommand.parseOptions("-o /tmp/file --config=file scale=-1 scale=2;ls scale= $(ls) --help")).isEmpty();
  }

  @Test
  void should_find_ditaa_context_with_startditaa_without_opts() {
    DitaaContext ditaaContext = Plantuml.findDitaaContext("@startditaa\n" +
      "+-----------+\n" +
      "|  Client   |\n" +
      "+-----------+\n" +
      "@endditaa");
    assertThat(ditaaContext).isNotNull();
    assertThat(ditaaContext.getOptions()).isNull();
    assertThat(ditaaContext.getSource()).isEqualTo("+-----------+\n" +
      "|  Client   |\n" +
      "+-----------+\n"
    );
  }

  @Test
  void should_find_ditaa_context_with_empty_startditaa_block() {
    DitaaContext ditaaContext = Plantuml.findDitaaContext("@startditaa\n@endditaa");
    assertThat(ditaaContext).isNotNull();
    assertThat(ditaaContext.getOptions()).isNull();
    assertThat(ditaaContext.getSource()).isEmpty();
  }

  @Test
  void should_keep_blank_line_after_startditaa_without_opts() {
    DitaaContext ditaaContext = Plantuml.findDitaaContext("@startditaa\n" +
      "\n" +
      "+-----------+\n" +
      "@endditaa");
    assertThat(ditaaContext).isNotNull();
    assertThat(ditaaContext.getOptions()).isNull();
    assertThat(ditaaContext.getSource()).isEqualTo("\n+-----------+\n");
  }

  @Test
  void should_extract_startditaa_block() {
    DitaaContext ditaaContext = Plantuml.findDitaaContext("@startuml\n" +
      "\n" +
      "  @startditaa -E\n" +
      "    Input                           Output\n" +
      "\n" +
      "+-----------+                     +----------+\n" +
      "|  Client   |=------------------->| Kroki.io |\n" +
      "+-----------+                     +----------+\n" +
      "\n  " +
      "@endditaa\n" +
      "" +
      "" +
      "" +
      "" +
      "" +
      "@endditaa\n" +
      "@enduml");
    assertThat(ditaaContext).isNotNull();
    assertThat(ditaaContext.getOptions()).isEqualTo(" -E");
    assertThat(ditaaContext.getSource()).isEqualTo("    Input                           Output\n" +
      "\n" +
      "+-----------+                     +----------+\n" +
      "|  Client   |=------------------->| Kroki.io |\n" +
      "+-----------+                     +----------+\n" +
      "\n"
    );
  }

  @Test
  void should_extract_ditaa_keyword_block() {
    DitaaContext ditaaContext = Plantuml.findDitaaContext("@startuml\n" +
      "\n" +
      "  ditaa(-E)\n" +
      "    Input                           Output\n" +
      "\n" +
      "+-----------+                     +----------+\n" +
      "|  Client   |=------------------->| Kroki.io |\n" +
      "+-----------+                     +----------+\n" +
      "\n  " +
      "@endditaa\n" +
      "" +
      "" +
      "" +
      "" +
      "" +
      "@endditaa\n" +
      "@enduml");
    assertThat(ditaaContext).isNotNull();
    assertThat(ditaaContext.getOptions()).isEqualTo("-E");
    assertThat(ditaaContext.getSource()).isEqualTo("    Input                           Output\n" +
      "\n" +
      "+-----------+                     +----------+\n" +
      "|  Client   |=------------------->| Kroki.io |\n" +
      "+-----------+                     +----------+\n" +
      "\n"
    );
  }

  @Test
  void should_extract_ditaa_keyword_block_without_opts() {
    DitaaContext ditaaContext = Plantuml.findDitaaContext("@startuml\n" +
      "\n" +
      "  ditaa  \n" +
      "    Input                           Output\n" +
      "\n" +
      "+-----------+                     +----------+\n" +
      "|  Client   |=------------------->| Kroki.io |\n" +
      "+-----------+                     +----------+\n" +
      "\n  " +
      "@endditaa\n" +
      "" +
      "" +
      "" +
      "" +
      "" +
      "@endditaa\n" +
      "@enduml");
    assertThat(ditaaContext).isNotNull();
    assertThat(ditaaContext.getOptions()).isNull();
    assertThat(ditaaContext.getSource()).isEqualTo("    Input                           Output\n" +
      "\n" +
      "+-----------+                     +----------+\n" +
      "|  Client   |=------------------->| Kroki.io |\n" +
      "+-----------+                     +----------+\n" +
      "\n"
    );
  }

  @Test
  void should_use_specified_theme() throws IOException, InterruptedException {
    String diagram = "@startuml\nBob->Alice:hello\n@enduml";
    JsonObject options = new JsonObject();
    options.put("theme", "minty");
    byte[] convert = plantumlCommand.convert(diagram, FileFormat.SVG, options);
    String osName = System.getProperty("os.name").toLowerCase();
    String expectedFileName = "./plantuml_with_minty_theme.svg";
    if (osName.contains("mac")) {
      expectedFileName = "./plantuml_with_minty_theme_macos.svg";
    }
    SnapshotAssert.assertThat(stripComments(new String(convert)))
      .matchesSnapshot(expectedFileName);
  }

  @ParameterizedTest
  @ValueSource(strings = {
    "plain\n!include /etc/hostname",
    "plain\r\n!include /etc/hostname",
    "plain from /etc",
    "plain $1",
    "plain\\",
    "../plain",
    "-version",
    "<C4/C4>"
  })
  void should_reject_a_theme_that_is_not_a_name(String theme) {
    JsonObject options = new JsonObject().put("theme", theme);
    assertThatThrownBy(() -> plantumlCommand.convert("@startuml\nBob->Alice:hello\n@enduml", FileFormat.SVG, options))
      .isInstanceOf(BadRequestException.class)
      .hasMessageStartingWith("Option theme must be the name of a PlantUML theme");
  }

  @Test
  void should_fail_the_conversion_when_the_theme_is_not_a_name(Vertx vertx, VertxTestContext testContext) {
    Plantuml plantuml = new Plantuml(vertx, new JsonObject().put("KROKI_SAFE_MODE", "secure"));
    JsonObject options = new JsonObject().put("theme", "plain\n!include /etc/hostname");
    plantuml.convert("@startuml\nBob->Alice:hello\n@enduml", "plantuml", FileFormat.SVG, options)
      .onComplete(testContext.failing(e -> testContext.verify(() -> {
        assertThat(e).isInstanceOf(BadRequestException.class);
        testContext.completeNow();
      })));
  }

  @Test
  void should_ignore_a_blank_theme() {
    assertThat(PlantumlCommand.themeName(new JsonObject().put("theme", "  "))).isNull();
    assertThat(PlantumlCommand.themeName(new JsonObject())).isNull();
    assertThat(PlantumlCommand.themeName(new JsonObject().put("theme", " cerulean-outline "))).isEqualTo("cerulean-outline");
  }

  @Test
  void should_include_awslib() throws IOException, InterruptedException {
    String diagram = "!include <awslib/AWSCommon>\n" +
      "!include <awslib/Groups/all.puml>\n" +
      "\n" +
      "AWSAccountGroup(externalAccount, \"AWS account external\") {\n" +
      "\n" +
      "}";
    byte[] convert = plantumlCommand.convert(diagram, FileFormat.SVG, new JsonObject());
    assertThat(new String(convert)).contains("xlink:href=\"data:image/png;base64,");
  }

  @Test
  void should_include_openiconic() throws IOException, InterruptedException {
    String diagram = "listopeniconic";
    byte[] convert = plantumlCommand.convert(diagram, FileFormat.SVG, new JsonObject());
    String output = new String(convert);
    int countOccurrences = (output.length() - output.replace("<path d=\"", "").length()) / "<path d=\"".length();
    assertThat(countOccurrences).isEqualTo(223); // 223 icons
  }

  private String read(String name) throws IOException {
    try (BufferedReader buffer = new BufferedReader(new InputStreamReader(PlantumlServiceTest.class.getClassLoader().getResourceAsStream(name)))) {
      return buffer.lines().collect(Collectors.joining("\n"));
    }
  }

  private String stripComments(String xmlContent) {
    return stripPlantUMLComments(xmlContent).replaceAll("<!--[\\s\\S]*?-->", "");
  }

  private String stripPlantUMLComments(String xmlContent) {
    return xmlContent.replaceAll("<\\?plantuml(-src)? [^?]+\\?>", "");
  }
}
