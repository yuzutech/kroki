package io.kroki.server.service;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class BytefieldServiceTest {

  private static final String NODE_FLAGS = "--disallow-code-generation-from-strings --permission --no-experimental-sqlite";

  @Test
  void should_not_pass_the_environment_of_the_server_to_the_bytefield_process() {
    Map<String, String> environment = Bytefield.environment(Map.of(
      "PATH", "/usr/local/bin:/usr/bin",
      "HOME", "/home/kroki",
      "AWS_SECRET_ACCESS_KEY", "secret",
      "KROKI_SAFE_MODE", "secure"
    ));
    assertThat(environment).containsOnly(
      Map.entry("PATH", "/usr/local/bin:/usr/bin"),
      Map.entry("NODE_OPTIONS", NODE_FLAGS)
    );
  }

  @Test
  void should_pass_the_path_whatever_the_case_of_its_name() {
    // on Windows, the variable is usually named "Path"
    Map<String, String> environment = Bytefield.environment(Map.of(
      "Path", "C:\\Program Files\\nodejs",
      "SystemRoot", "C:\\Windows",
      "USERPROFILE", "C:\\Users\\kroki"
    ));
    assertThat(environment).containsOnly(
      Map.entry("Path", "C:\\Program Files\\nodejs"),
      Map.entry("SystemRoot", "C:\\Windows"),
      Map.entry("NODE_OPTIONS", NODE_FLAGS)
    );
  }

  @Test
  void should_keep_the_node_options_of_the_server() {
    Map<String, String> environment = Bytefield.environment(Map.of("NODE_OPTIONS", "--max-old-space-size=256"));
    assertThat(environment).containsOnly(
      Map.entry("NODE_OPTIONS", "--max-old-space-size=256 " + NODE_FLAGS)
    );
  }

  @Test
  void should_set_the_node_options_when_the_server_has_none() {
    assertThat(Bytefield.environment(Map.of())).containsOnly(Map.entry("NODE_OPTIONS", NODE_FLAGS));
    assertThat(Bytefield.environment(Map.of("NODE_OPTIONS", " "))).containsOnly(Map.entry("NODE_OPTIONS", NODE_FLAGS));
  }
}
