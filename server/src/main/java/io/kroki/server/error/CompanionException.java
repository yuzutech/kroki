package io.kroki.server.error;

/**
 * A companion container failed to convert a diagram for a reason that is not the diagram source (status code 5xx).
 * <p>
 * The message is the error reported by the companion, it is returned to the client with the same status code.
 */
public class CompanionException extends RuntimeException {

  private final int statusCode;
  private final ErrorType type;

  public CompanionException(String message, int statusCode, ErrorType type) {
    super(message);
    this.statusCode = statusCode;
    this.type = type;
  }

  public int getStatusCode() {
    return statusCode;
  }

  public ErrorType getType() {
    return type;
  }
}
