package io.kroki.server.service;

import com.fasterxml.jackson.core.JsonLocation;
import com.fasterxml.jackson.core.JsonParseException;
import io.kroki.server.error.*;
import io.kroki.server.format.ContentType;
import io.kroki.server.format.FileFormat;
import io.kroki.server.log.Logging;
import io.kroki.server.response.Caching;
import io.kroki.server.response.DiagramResponse;
import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.core.MultiMap;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.MIMEHeader;
import io.vertx.ext.web.ParsedHeaderValue;
import io.vertx.ext.web.RoutingContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class DiagramHandler {

  public static final String SOURCE_CONTENT_TYPE = "text/plain; charset=utf-8";

  private static final Logger logger = LoggerFactory.getLogger(DiagramHandler.class);
  private final DiagramService service;
  private final Logging logging;
  private final DiagramResponse diagramResponse;

  public DiagramHandler(DiagramService service) {
    this(service, null);
  }

  public DiagramHandler(DiagramService service, Caching caching) {
    this.service = service;
    this.logging = new Logging(logger);
    this.diagramResponse = new DiagramResponse(caching);
  }

  public Handler<RoutingContext> createRequestReceived(String serviceName) {
    return routingContext -> {
      logging.requestReceived(routingContext, serviceName);
      routingContext.next();
    };
  }

  public Handler<RoutingContext> createGet(String serviceName) {
    return routingContext -> {
      HttpServerRequest request = routingContext.request();
      String outputFormat = request.getParam("output_format");
      FileFormat fileFormat;
      try {
        fileFormat = validate(serviceName, outputFormat);
      } catch (UnsupportedFormatException e) {
        routingContext.fail(e);
        return;
      }
      String sourceEncoded = request.getParam("source_encoded");
      try {
        String sourceDecoded = service.getSourceDecoder().decode(sourceEncoded);
        MultiMap headers = request.headers();
        MultiMap params = request.params();
        JsonObject options = getOptions(new JsonObject(), headers, params);
        convert(routingContext, sourceDecoded, serviceName, fileFormat, options);
      } catch (DecodeException e) {
        routingContext.fail(new BadRequestException(e.getMessage(), e, ErrorType.DECODE));
      }
    };
  }

  /**
   * Returns the diagram source encoded in the URL as plain text, without converting it.
   */
  public Handler<RoutingContext> createGetSource() {
    return routingContext -> {
      String sourceEncoded = routingContext.request().getParam("source_encoded");
      try {
        String sourceDecoded = service.getSourceDecoder().decode(sourceEncoded);
        HttpServerResponse response = routingContext.response();
        // the source is user-provided content, a browser must not interpret it as anything other than plain text
        response.putHeader("X-Content-Type-Options", "nosniff");
        diagramResponse.end(response, sourceDecoded, SOURCE_CONTENT_TYPE, Buffer.buffer(sourceDecoded));
      } catch (DecodeException e) {
        routingContext.fail(new BadRequestException(e.getMessage(), e, ErrorType.DECODE));
      }
    };
  }

  public Handler<RoutingContext> createPost(String serviceName) {
    return routingContext -> {
      try {
        FileFormat fileFormat;
        String diagramSource;
        JsonObject jsonBody;
        MIMEHeader contentType = routingContext.parsedHeaders().contentType();
        if (contentType != null && contentType.value() != null && contentType.value().equals("application/json")) {
          String bodyAsString = routingContext.body().asString();
          if (bodyAsString == null || bodyAsString.trim().isEmpty()) {
            routingContext.fail(new BadRequestException("Request body must not be empty."));
            return;
          }
          jsonBody = parseJsonBody(bodyAsString);
          diagramSource = jsonBody.getString("diagram_source");
          if (diagramSource == null || diagramSource.trim().isEmpty()) {
            routingContext.fail(new BadRequestException("Field diagram_source must not be empty."));
            return;
          }
          fileFormat = getOutputFileFormatFromJsonRequest(serviceName, routingContext, jsonBody);
        } else if (contentType != null && contentType.value() != null && contentType.value().startsWith("multipart/")) {
          // the body handler does not expose the raw body of a multipart request
          routingContext.fail(new BadRequestException("A " + contentType.value() + " request body is not supported. Send the diagram source as plain text (Content-Type: text/plain) or as JSON (Content-Type: application/json)."));
          return;
        } else {
          // assumes that the Content-Type is "plain/text" (default)
          jsonBody = new JsonObject();
          diagramSource = routingContext.body().asString();
          if (diagramSource == null || diagramSource.trim().isEmpty()) {
            routingContext.fail(new BadRequestException("Request body must not be empty."));
            return;
          }
          fileFormat = getOutputFileFormatFromTextRequest(serviceName, routingContext);
        }
        HttpServerRequest request = routingContext.request();
        MultiMap headers = request.headers();
        MultiMap params = request.params();
        JsonObject diagramOptions = getDiagramOptions(jsonBody);
        JsonObject options = getOptions(diagramOptions, headers, params);
        convert(routingContext, diagramSource, serviceName, fileFormat, options);
      } catch (BadRequestException e) {
        routingContext.fail(e);
      }
    };
  }

  /**
   * Parses the body of a JSON request.
   *
   * @throws BadRequestException if the body is not a JSON object, the message tells the client where the JSON is invalid
   */
  static JsonObject parseJsonBody(String body) {
    try {
      return new JsonObject(body);
    } catch (io.vertx.core.json.DecodeException e) {
      String message = "The request body is not a valid JSON object.";
      if (e.getCause() instanceof JsonParseException parseException) {
        message = "The request body is not a valid JSON object: " + parseException.getOriginalMessage();
        JsonLocation location = parseException.getLocation();
        if (location != null && location.getLineNr() > 0) {
          message += " (line: " + location.getLineNr() + ", column: " + location.getColumnNr() + ")";
        }
      }
      throw new BadRequestException(message, e, ErrorType.INVALID_REQUEST);
    }
  }

  static JsonObject getDiagramOptions(JsonObject jsonBody) {
    try {
      return jsonBody.getJsonObject("diagram_options", new JsonObject());
    } catch (ClassCastException e) {
      throw new BadRequestException("Field diagram_options must be a JSON object.", e, ErrorType.INVALID_REQUEST);
    }
  }

  private FileFormat getOutputFileFormatFromTextRequest(String serviceName, RoutingContext routingContext) {
    String outputFormat = routingContext.request().getParam("output_format");
    if (outputFormat != null) {
      return validate(serviceName, outputFormat);
    }
    return getOutputFileFormatFromAcceptHeaders(serviceName, routingContext);
  }

  private FileFormat getOutputFileFormatFromJsonRequest(String serviceName, RoutingContext routingContext, JsonObject jsonBody) {
    String outputFormat = routingContext.request().getParam("output_format");
    if (outputFormat != null) {
      return validate(serviceName, outputFormat);
    }
    outputFormat = jsonBody.getString("output_format");
    if (outputFormat != null) {
      return validate(serviceName, outputFormat);
    }
    return getOutputFileFormatFromAcceptHeaders(serviceName, routingContext);
  }

  private FileFormat getOutputFileFormatFromAcceptHeaders(String serviceName, RoutingContext routingContext) {
    List<MIMEHeader> acceptedHeaders = routingContext.parsedHeaders()
      .accept()
      .stream()
      .sorted(Comparator.comparingInt(ParsedHeaderValue::weightedOrder).reversed())
      .toList();
    List<FileFormat> supportedFormats = service.getSupportedFormats();
    if (acceptedHeaders.isEmpty()) {
      throw new UndefinedOutputFormatException(serviceName, supportedFormats);
    }
    for (MIMEHeader accept : acceptedHeaders) {
      if (accept.weight() <= 0) {
        continue;
      }
      FileFormat fileFormat = ContentType.get(accept.value());
      if (fileFormat != null && supportedFormats.contains(fileFormat)) {
        return fileFormat;
      }
    }
    List<String> mimeTypes = acceptedHeaders.stream()
      .map(ParsedHeaderValue::value)
      .toList();
    throw new UnsupportedMimeTypeException(mimeTypes, serviceName, supportedFormats);
  }

  static JsonObject getOptions(JsonObject diagramOptions, MultiMap headers, MultiMap params) {
    Map<String, Object> options = new HashMap<>();
    for (Map.Entry<String, String> paramEntry : params.entries()) {
      if (paramEntry.getKey().equalsIgnoreCase("source_encoded") || paramEntry.getKey().equalsIgnoreCase("output_format")) {
        continue;
      }
      options.put(paramEntry.getKey().toLowerCase(), paramEntry.getValue());
    }
    for (Map.Entry<String, String> headerEntry : headers.entries()) {
      if (headerEntry.getKey().toLowerCase().startsWith("kroki-diagram-options-")) {
        String key = headerEntry.getKey().toLowerCase().replace("kroki-diagram-options-", "");
        options.put(key, headerEntry.getValue());
      }
    }
    for (String diagramOptionName : diagramOptions.fieldNames()) {
      Object value = diagramOptions.getValue(diagramOptionName);
      options.put(diagramOptionName.toLowerCase(), value);
    }
    return new JsonObject(options);
  }

  // delegate

  public FileFormat validate(String serviceName, String outputFormat) {
    FileFormat fileFormat = FileFormat.get(outputFormat);
    List<FileFormat> supportedFormats = service.getSupportedFormats();
    if (fileFormat == null || !supportedFormats.contains(fileFormat)) {
      throw new UnsupportedFormatException(outputFormat, serviceName, supportedFormats);
    }
    return fileFormat;
  }

  public void convert(RoutingContext routingContext, String sourceDecoded, String serviceName, FileFormat fileFormat, JsonObject options) {
    long start = System.currentTimeMillis();
    // some diagram libraries only support LF line endings
    String normalizedSource = sourceDecoded.replace("\r\n", "\n").replace('\r', '\n');
    Future<Buffer> result = service.convert(normalizedSource, serviceName, fileFormat, options);
    result.onComplete(buffer -> {
      logging.convert(routingContext, start, serviceName, fileFormat);
      if (buffer == null) {
        routingContext.fail(new BadRequestException("The service did not return a response."));
      } else {
        HttpServerResponse response = routingContext.response();
        if (!response.closed()) {
          diagramResponse.end(response, normalizedSource, fileFormat, buffer);
        }
      }
    }, routingContext::fail);
  }

  public DiagramService getService() {
    return service;
  }
}
