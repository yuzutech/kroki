package io.kroki.server.action;

import io.kroki.server.unit.TimeValue;
import io.vertx.core.json.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

public class Commander {

  private static final Logger logger = LoggerFactory.getLogger(Commander.class);
  protected TimeValue commandTimeout;
  protected TimeValue readStdoutTimeout;
  protected TimeValue readStderrTimeout;
  private final CommandStatusHandler commandStatusHandler;

  public Commander(JsonObject config) {
    this(config, new CommandStatusHandler() {
      public byte[] handle(int exitValue, byte[] stdout, byte[] stderr) {
        return CommandStatusHandler.super.handle(exitValue, stdout, stderr);
      }
    });
  }

  public Commander(JsonObject config, CommandStatusHandler commandStatusHandler) {
    String commandTimeoutValue = config.getString("KROKI_COMMAND_TIMEOUT", "5s");
    this.commandTimeout = TimeValue.parseTimeValue(commandTimeoutValue, "KROKI_COMMAND_TIMEOUT");
    String readStdoutTimeoutValue = config.getString("KROKI_COMMAND_READ_STDOUT_TIMEOUT", "2s");
    this.readStdoutTimeout = TimeValue.parseTimeValue(readStdoutTimeoutValue, "KROKI_COMMAND_READ_STDOUT_TIMEOUT");
    String readStderrTimeoutValue = config.getString("KROKI_COMMAND_READ_STDERR_TIMEOUT", "2s");
    this.readStderrTimeout = TimeValue.parseTimeValue(readStderrTimeoutValue, "KROKI_COMMAND_READ_STDERR_TIMEOUT");
    this.commandStatusHandler = commandStatusHandler;
  }

  public byte[] execute(byte[] source, String... cmd) throws IOException, InterruptedException, IllegalStateException {
    return execute(source, Collections.emptyMap(), cmd);
  }

  /**
   * Run the command with the environment of the server, plus the given variables.
   */
  public byte[] execute(byte[] source, Map<String, String> environment, String... cmd) throws IOException, InterruptedException, IllegalStateException {
    return execute(source, environment, true, cmd);
  }

  /**
   * Run the command with the given variables only: the command does not inherit the environment of the server.
   * Use it for a command that evaluates the diagram source as code, so that a diagram that escapes the sandbox
   * of the diagram library cannot read the environment variables of the server (which may hold secrets).
   */
  public byte[] executeWithEnvironmentOnly(byte[] source, Map<String, String> environment, String... cmd) throws IOException, InterruptedException, IllegalStateException {
    return execute(source, environment, false, cmd);
  }

  private byte[] execute(byte[] source, Map<String, String> environment, boolean inheritEnvironment, String... cmd) throws IOException, InterruptedException, IllegalStateException {
    ProcessBuilder builder = new ProcessBuilder();
    builder.command(cmd);
    if (!inheritEnvironment) {
      builder.environment().clear();
    }
    if (!environment.isEmpty()) {
      builder.environment().putAll(environment);
    }
    //builder.redirectError(ProcessBuilder.Redirect.PIPE);
    //builder.redirectInput(ProcessBuilder.Redirect.PIPE);
    Process process = builder.start();

    ByteArrayOutputStream stdoutBuffer = new ByteArrayOutputStream();
    Thread processStdoutReader = readProcessStdout(process, stdoutBuffer);
    ByteArrayOutputStream stderrBuffer = new ByteArrayOutputStream();
    Thread readProcessStderr = readProcessStderr(process, stderrBuffer);

    // the command can exit before reading its whole input (for instance, on a syntax error at the beginning of a large diagram),
    // writing to stdin then fails with "Broken pipe": the exit code and stderr tell what went wrong, not this exception.
    IOException stdinException = null;
    try (OutputStream stdin = process.getOutputStream()) {
      stdin.write(source);
    } catch (IOException e) {
      stdinException = e;
    }

    process.waitFor(this.commandTimeout.duration(), this.commandTimeout.timeUnit());
    // writing to stdout is asynchronous, wait until there is no more data in the stdout stream
    processStdoutReader.join(readStdoutTimeout.millis());
    // writing to stderr is asynchronous, wait until there is no more data in the stderr stream
    readProcessStderr.join(readStderrTimeout.millis());
    byte[] output = stdoutBuffer.toByteArray();

    if (process.isAlive()) {
      process.destroyForcibly();
      throw new InterruptedIOException("Process was forcibly killed (not responding after " + this.commandTimeout + " seconds)");
    }
    int exitValue = process.exitValue();
    if (stdinException != null && exitValue == 0) {
      logger.error("Error while writing to stdin on command: " + Arrays.toString(cmd), stdinException);
      throw stdinException;
    }
    return commandStatusHandler.handle(exitValue, output, stderrBuffer.toByteArray());
  }

  private static Thread readProcessStdout(final Process process, final ByteArrayOutputStream buffer) {
    InputStream input = process.getInputStream();
    Thread thread = new Thread(() -> {
      byte[] data = new byte[2048];
      int index;
      try {
        while ((index = input.read(data, 0, data.length)) != -1) {
          buffer.write(data, 0, index);
        }
      } catch (IOException e) {
        throw new RuntimeException("Unable to read stdout", e);
      }
    });
    thread.start();
    return thread;
  }

  private static Thread readProcessStderr(final Process process, final ByteArrayOutputStream buffer) {
    InputStream input = process.getErrorStream();
    Thread thread = new Thread(() -> {
      byte[] data = new byte[2048];
      int index;
      try {
        while ((index = input.read(data, 0, data.length)) != -1) {
          buffer.write(data, 0, index);
        }
      } catch (IOException e) {
        throw new RuntimeException("Unable to read stderr", e);
      }
    });
    thread.start();
    return thread;
  }
}
