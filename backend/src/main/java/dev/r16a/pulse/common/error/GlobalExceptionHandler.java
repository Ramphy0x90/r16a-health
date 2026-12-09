package dev.r16a.pulse.common.error;

import dev.r16a.pulse.common.crypto.SecretBox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The one place that turns exceptions into RFC 9457 problem responses. Unexpected errors are
 * logged with their stack trace on the server and reduced to a generic message for the client.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ProblemDetail> api(ApiException e) {
        return problem(e.status(), e.getMessage(), null);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> validation(MethodArgumentNotValidException e) {
        List<Map<String, String>> errors = e.getBindingResult().getFieldErrors().stream()
                .map(GlobalExceptionHandler::fieldError)
                .toList();
        return problem(HttpStatus.BAD_REQUEST, "The request has invalid fields.", Map.of("errors", errors));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> unreadable(HttpMessageNotReadableException e) {
        return problem(HttpStatus.BAD_REQUEST, "The request body is not valid JSON for this endpoint.", null);
    }

    /** A path id that is not a UUID is the client's mistake, so it is a 400 and not a generic 500. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ProblemDetail> typeMismatch(MethodArgumentTypeMismatchException e) {
        return problem(HttpStatus.BAD_REQUEST, "A value in the path or query has the wrong type.", null);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ProblemDetail> methodNotAllowed(HttpRequestMethodNotSupportedException e) {
        return problem(HttpStatus.METHOD_NOT_ALLOWED, "This method is not allowed on this resource.", null);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ProblemDetail> noResource(NoResourceFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Not found.", null);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ProblemDetail> denied(AccessDeniedException e) {
        return problem(HttpStatus.FORBIDDEN, "You do not have access to this resource.", null);
    }

    @ExceptionHandler(SecretBox.SecretException.class)
    public ResponseEntity<ProblemDetail> secret(SecretBox.SecretException e) {
        // The message is generic by construction, but the cause is still not returned to the client.
        log.error("Stored secret could not be read or written");
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "A stored secret could not be processed.", null);
    }

    /**
     * A client that goes away mid-response is normal. It is logged at debug without a stack trace, and no
     * body is written, because the connection is already gone. Any other I/O failure goes to the generic path.
     */
    @ExceptionHandler({AsyncRequestNotUsableException.class, IOException.class})
    public ResponseEntity<ProblemDetail> disconnectOrUnexpected(Exception e, HttpServletResponse response) {
        if (isClientGone(e)) {
            log.debug("Client disconnected during a response: {}", e.getClass().getSimpleName());
            return null;
        }
        return unexpected(e, response);
    }

    /**
     * A response that is already committed, or an event stream, cannot take a problem body. The error
     * is still logged, and returning null tells Spring that nothing more should be written.
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> unexpected(Exception e, HttpServletResponse response) {
        // Spring wraps a socket failure in its own exception while it writes a body, so the client-gone
        // check runs here too. Otherwise a normal disconnect is logged as an error.
        if (isClientGone(e)) {
            log.debug("Client disconnected during a response: {}", e.getClass().getSimpleName());
            return null;
        }
        log.error("Unhandled error", e);
        if (response.isCommitted() || isEventStream(response)) {
            return null;
        }
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong. Check the server log with the request id.", null);
    }

    /** Walks the cause chain, because the container often wraps the socket error it saw. */
    private static boolean isClientGone(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof AsyncRequestNotUsableException || t.getClass().getName().endsWith("ClientAbortException")) {
                return true;
            }
            if (t instanceof IOException && isPeerGoneMessage(t.getMessage())) {
                return true;
            }
        }
        return false;
    }

    /** Windows reports a reset as "aborted by the software", and Linux as "Broken pipe" or "Connection reset". */
    private static boolean isPeerGoneMessage(String message) {
        if (message == null) {
            return false;
        }
        String lower = message.toLowerCase(Locale.ROOT);
        return lower.contains("broken pipe") || lower.contains("connection reset")
                || lower.contains("connection aborted") || lower.contains("aborted by the software");
    }

    private static boolean isEventStream(HttpServletResponse response) {
        String type = response.getContentType();
        return type != null && type.startsWith(org.springframework.http.MediaType.TEXT_EVENT_STREAM_VALUE);
    }

    private static Map<String, String> fieldError(FieldError error) {
        // The rejected value is omitted on purpose, so a password or token never comes back in a response.
        return Map.of("field", error.getField(), "message", String.valueOf(error.getDefaultMessage()));
    }

    private static ResponseEntity<ProblemDetail> problem(HttpStatusCode status, String detail, Map<String, Object> extra) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(status, detail);
        body.setType(URI.create("about:blank"));
        body.setTitle(HttpStatus.valueOf(status.value()).getReasonPhrase());
        if (extra != null) {
            extra.forEach(body::setProperty);
        }
        return ResponseEntity.status(status).contentType(org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON).body(body);
    }
}
