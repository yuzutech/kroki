package io.kroki.server.error;

import com.kitfox.svg.SVGException;
import io.kroki.server.log.Logging;
import io.vertx.core.Vertx;
import io.vertx.core.VertxException;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.http.HttpServerResponse;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.MIMEHeader;
import io.vertx.ext.web.RoutingContext;
import io.vertx.ext.web.handler.BodyHandler;
import org.owasp.html.HtmlPolicyBuilder;
import org.owasp.html.PolicyFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.AbstractMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeoutException;

public class ErrorHandler implements io.vertx.ext.web.handler.ErrorHandler {

  private static final Map<Integer, String> statusMessageMap = Map.ofEntries(
    new AbstractMap.SimpleEntry<>(400, "Bad Request"),
    new AbstractMap.SimpleEntry<>(401, "Unauthorized"),
    new AbstractMap.SimpleEntry<>(402, "Payment Required"),
    new AbstractMap.SimpleEntry<>(403, "Forbidden"),
    new AbstractMap.SimpleEntry<>(404, "Not Found"),
    new AbstractMap.SimpleEntry<>(405, "Method Not Allowed"),
    new AbstractMap.SimpleEntry<>(406, "Not Acceptable"),
    new AbstractMap.SimpleEntry<>(407, "Proxy Authentication Required"),
    new AbstractMap.SimpleEntry<>(408, "Request Timeout"),
    new AbstractMap.SimpleEntry<>(409, "Conflict"),
    new AbstractMap.SimpleEntry<>(410, "Gone"),
    new AbstractMap.SimpleEntry<>(411, "Length Required"),
    new AbstractMap.SimpleEntry<>(412, "Precondition Failed"),
    new AbstractMap.SimpleEntry<>(413, "Content Too Large"),
    new AbstractMap.SimpleEntry<>(414, "URI Too Long"),
    new AbstractMap.SimpleEntry<>(415, "Unsupported Media Type"),
    new AbstractMap.SimpleEntry<>(416, "Range Not Satisfiable"),
    new AbstractMap.SimpleEntry<>(417, "Expectation Failed"),
    new AbstractMap.SimpleEntry<>(418, "I'm a teapot"),
    new AbstractMap.SimpleEntry<>(421, "Misdirected Request"),
    new AbstractMap.SimpleEntry<>(422, "Unprocessable Content"),
    new AbstractMap.SimpleEntry<>(423, "Locked"),
    new AbstractMap.SimpleEntry<>(424, "Failed Dependency"),
    new AbstractMap.SimpleEntry<>(425, "Too Early"),
    new AbstractMap.SimpleEntry<>(426, "Upgrade Required"),
    new AbstractMap.SimpleEntry<>(428, "Precondition Required"),
    new AbstractMap.SimpleEntry<>(429, "Too Many Requests"),
    new AbstractMap.SimpleEntry<>(431, "Request Header Fields Too Large"),
    new AbstractMap.SimpleEntry<>(451, "Unavailable For Legal Reasons")
  );
  private static final Logger logger = LoggerFactory.getLogger(ErrorHandler.class);
  private final Logging logging;

  /**
   * Flag to enable/disable printing the full stack trace of exceptions.
   */
  private final boolean displayExceptionDetails;

  /**
   * Cached template for rendering the html errors
   */
  private final String errorTemplate;

  private final PolicyFactory htmlSanitizer;

  /**
   * Maximum size of a request body in bytes, reported to the client when the body is too large.
   */
  private final long bodyLimit;

  public ErrorHandler(Vertx vertx, boolean displayExceptionDetails) {
    this(vertx, displayExceptionDetails, BodyHandler.DEFAULT_BODY_LIMIT);
  }

  public ErrorHandler(Vertx vertx, boolean displayExceptionDetails, long bodyLimit) {
    this.displayExceptionDetails = displayExceptionDetails;
    this.bodyLimit = bodyLimit;
    String stylesheet = vertx.fileSystem().readFileBlocking("web/root/css/main.css").toString();
    String logo = vertx.fileSystem().readFileBlocking("web/root/assets/logo.svg").toString();
    this.errorTemplate = vertx.fileSystem().readFileBlocking("web/error.html").toString()
      .replace("{stylesheet}", stylesheet)
      .replace("{logo}", logo);
    this.logging = new Logging(logger);
    this.htmlSanitizer = new HtmlPolicyBuilder().toFactory();
  }

  @Override
  public void handle(RoutingContext context) {
    Throwable failure = context.failure();
    int errorCode = context.statusCode();
    final String errorMessage;
    final String statusMessage;
    String htmlErrorMessage = null;
    final ErrorType errorType;
    if (errorCode == 404) {
      statusMessage = "Not Found";
      errorMessage = statusMessage;
      errorType = ErrorType.NOT_FOUND;
    } else if (failure instanceof BadRequestException
            || failure instanceof IllegalStateException
            || failure instanceof MethodNotAllowedException) {
      if (failure instanceof BadRequestException) {
        int statusCode = ((BadRequestException) failure).getStatusCode();
        if (statusCode != -1) {
          errorCode = statusCode;
        }
      }
      if (errorCode < 400 || errorCode >= 500) {
        errorCode = 400;
        statusMessage = "Bad Request";
      } else {
        statusMessage = statusMessageMap.getOrDefault(errorCode, "Bad Request");
      }
      if (failure instanceof MethodNotAllowedException) {
        context.response().putHeader("Allow", ((MethodNotAllowedException) failure).getAllowMethods());
      }
      errorMessage = failure.getMessage();
      if (failure instanceof BadRequestException) {
        htmlErrorMessage = ((BadRequestException) failure).getMessageHTML();
        errorType = ((BadRequestException) failure).getType();
      } else if (failure instanceof MethodNotAllowedException) {
        errorType = ErrorType.METHOD_NOT_ALLOWED;
      } else {
        errorType = ErrorType.INVALID_REQUEST;
      }
    } else if (failure instanceof CompanionException companionException) {
      errorCode = companionException.getStatusCode();
      errorMessage = failure.getMessage();
      statusMessage = switch (errorCode) {
        case 502 -> "Bad Gateway";
        case 504 -> "Gateway Timeout";
        default -> "Internal Server Error";
      };
      errorType = companionException.getType();
    } else if (failure instanceof ServiceUnavailableException) {
      errorCode = 503;
      errorMessage = failure.getMessage();
      statusMessage = "Service Unavailable";
      htmlErrorMessage = ((ServiceUnavailableException) failure).getMessageHTML();
      errorType = ErrorType.SERVICE_UNAVAILABLE;
    } else if (isTimeout(failure)) {
      errorCode = 504;
      statusMessage = "Gateway Timeout";
      errorMessage = "The diagram conversion timed out. The diagram may be too large or too complex, or the server is busy: simplify the diagram or retry later.";
      errorType = ErrorType.TIMEOUT;
    } else if (errorCode >= 400 && errorCode <= 499) {
      // the request was rejected by a Vert.x handler (body handler, CORS handler...) before reaching Kroki
      statusMessage = statusMessageMap.getOrDefault(errorCode, "Bad Request");
      errorMessage = getClientErrorMessage(errorCode, failure, statusMessage);
      errorType = ErrorType.INVALID_REQUEST;
    } else {
      if (errorCode < 400 || errorCode > 599) {
        // unexpected error code!
        logger.warn("Unexpected error code in ErrorHandler. Got: " + errorCode + ". Error code must be within 400 and 599, fallback to 500");
        errorCode = 500;
      }
      if (displayExceptionDetails && failure != null) {
        errorMessage = Objects.requireNonNullElse(failure.getMessage(), "Internal Server Error");
      } else {
        errorMessage = "Internal Server Error";
      }
      statusMessage = "Internal Server Error";
      errorType = ErrorType.INTERNAL;
    }
    handleError(new ErrorContext(context.request(), context.response(), statusMessage, new ErrorInfo(context.failure(), errorCode, errorMessage, htmlErrorMessage, errorType)));
  }

  private String getClientErrorMessage(int errorCode, Throwable failure, String statusMessage) {
    if (errorCode == 413) {
      return "The request body exceeds " + bodyLimit + " bytes. You can update this value by setting KROKI_BODY_LIMIT environment variable.";
    }
    if (errorCode == 403 && failure instanceof VertxException) {
      // CORS handler
      return "The Origin header of the request is not a valid origin.";
    }
    if (errorCode == 400 && failure != null) {
      // body handler
      return "Unable to read the request body. Send the diagram source as plain text (Content-Type: text/plain) or as JSON (Content-Type: application/json).";
    }
    return statusMessage;
  }

  private static boolean isTimeout(Throwable failure) {
    // InterruptedIOException: a diagram library process was killed because it did not complete in time
    // TimeoutException: a companion container did not respond in time
    return failure instanceof InterruptedIOException || failure instanceof TimeoutException;
  }

  public void handleError(ErrorContext errorContext) {
    HttpServerResponse response = errorContext.getResponse();
    response.setStatusMessage(errorContext.getStatusMessage());
    int errorCode = errorContext.getErrorCode();
    Level level = (errorCode >= 400 && errorCode <= 499) ? Level.WARN : Level.ERROR;
    logging.log(level, errorContext.getRequest(), errorContext.getErrorInfo());
    response.setStatusCode(errorCode);
    ErrorInfo errorInfo = errorContext.getErrorInfo();
    if (!sendErrorResponseMIME(response, errorInfo) && !sendErrorAcceptMIME(response, errorContext.getAcceptableMimes(), errorInfo)) {
      // fallback plain/text
      sendError(response, "text/plain", errorInfo);
    }
  }

  private boolean sendErrorResponseMIME(HttpServerResponse response, ErrorInfo errorInfo) {
    // does the response already set the mime type?
    String mime = response.headers().get(HttpHeaders.CONTENT_TYPE);
    return mime != null && sendError(response, mime, errorInfo);
  }

  private boolean sendErrorAcceptMIME(HttpServerResponse response, List<MIMEHeader> acceptableMimes, ErrorInfo errorInfo) {
    // respect the client accept order
    for (MIMEHeader accept : acceptableMimes) {
      if (sendError(response, accept.value(), errorInfo)) {
        return true;
      }
    }
    return false;
  }

  private boolean sendError(HttpServerResponse response, String mime, ErrorInfo errorInfo) {
    Throwable failure = errorInfo.getFailure();
    int errorCode = errorInfo.getCode();
    String errorMessage = errorInfo.getMessage();
    final String title = "\uD83E\uDD16 bip... bip... something wrong happened!";
    if (mime.startsWith("text/html")) {
      StringBuilder stack = new StringBuilder();
      if (failure != null && displayExceptionDetails) {
        for (StackTraceElement elem : failure.getStackTrace()) {
          stack.append("<li>");
          stack.append(htmlSanitizer.sanitize(elem.toString()));
          stack.append("</li>");
        }
      }
      response.putHeader(HttpHeaders.CONTENT_TYPE, "text/html");
      response.end(
        errorTemplate
          .replace("{title}", title)
          .replace("{errorCode}", Integer.toString(errorCode))
          .replace("{errorMessage}", htmlSanitizer.sanitize(errorInfo.getHtmlMessage()))
          .replace("{stackTrace}", stack.toString())
      );
      return true;
    }

    if (mime.startsWith("application/json")) {
      JsonObject jsonError = new JsonObject();
      JsonObject error = new JsonObject()
        .put("code", errorCode)
        .put("type", errorInfo.getType().getValue())
        .put("message", errorMessage);
      if (failure instanceof DiagramException diagramException) {
        if (diagramException.getLine() != null) {
          // the location has its own fields, remove it from the message
          error.put("message", diagramException.getReason());
          error.put("line", diagramException.getLine());
          if (diagramException.getColumn() != null) {
            error.put("column", diagramException.getColumn());
          }
        }
      }
      jsonError.put("error", error);
      if (failure != null && displayExceptionDetails) {
        JsonArray stack = new JsonArray();
        for (StackTraceElement elem : failure.getStackTrace()) {
          stack.add(elem.toString());
        }
        jsonError.put("stack", stack);
      }
      response.putHeader(HttpHeaders.CONTENT_TYPE, "application/json");
      response.end(jsonError.encode());
      return true;
    }

    if (mime.startsWith("text/plain")) {
      String completeErrorMessage = getCompleteErrorMessage(failure, errorCode, errorMessage);
      response.putHeader(HttpHeaders.CONTENT_TYPE, "text/plain");
      response.end(completeErrorMessage);
      return true;
    }

    if (mime.startsWith("image/svg+xml")) {
      String completeErrorMessage = getCompleteErrorMessage(failure, errorCode, errorMessage);
      try {
        String svgImage = ErrorImage.buildSVGImage(completeErrorMessage).getSource();
        response.putHeader(HttpHeaders.CONTENT_TYPE, "image/svg+xml");
        response.end(svgImage);
        return true;
      } catch (IOException | SVGException e) {
        logger.warn("Unable to generate error image", e);
        return false;
      }
    }

    if (mime.startsWith("image/png") || mime.startsWith("image/*")) {
      String completeErrorMessage = getCompleteErrorMessage(failure, errorCode, errorMessage);
      try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
        BufferedImage bufferedImage = ErrorImage.buildPNGImage(completeErrorMessage);
        ImageIO.write(bufferedImage, "png", output);
        response.putHeader(HttpHeaders.CONTENT_TYPE, "image/png");
        response.end(Buffer.buffer(output.toByteArray()));
        return true;
      } catch (IOException | SVGException e) {
        logger.warn("Unable to generate error image", e);
        return false;
      }
    }

    return false;
  }

  private String getCompleteErrorMessage(Throwable failure, int errorCode, String errorMessage) {
    StringBuilder sb = new StringBuilder();
    sb.append("Error ");
    sb.append(errorCode);
    sb.append(": ");
    sb.append(errorMessage);
    if (failure != null && displayExceptionDetails) {
      for (StackTraceElement elem : failure.getStackTrace()) {
        sb.append("\tat ").append(elem).append("\n");
      }
    }
    return sb.toString();
  }
}
