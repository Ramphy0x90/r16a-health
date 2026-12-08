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
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import jakarta.servlet.http.HttpServletResponse;

import java.net.URI;
import java.util.List;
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
     * A client that went away mid-response is normal, so it is logged at debug and nothing is written.
     */
    @ExceptionHandler(AsyncRequestNotUsableException.class)
    public void clientGone(AsyncRequestNotUsableException e) {
        log.debug("Client disconnected before the response finished");
    }

    /**
     * A response that is already committed, or an event stream, cannot take a problem body. The error
     * is still logged, and returning null tells Spring that nothing more should be written.
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> unexpected(Exception e, HttpServletResponse response) {
        log.error("Unhandled error", e);
        if (response.isCommitted() || isEventStream(response)) {
            return null;
        }
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong. Check the server log with the request id.", null);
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
