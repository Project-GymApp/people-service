package com.virtue.people.api.error;

import com.virtue.people.config.CorrelationId;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ProblemDetail handle(ApiException e, HttpServletRequest request) {
        return problem(e.status(), e.title(), e.getMessage(), e.type().toString(), request);
    }

    @ExceptionHandler(InvalidFields.class)
    public ProblemDetail handle(InvalidFields e, HttpServletRequest request) {
        ProblemDetail problem = handle((ApiException) e, request);
        problem.setProperty("errors", e.errors());
        return problem;
    }

    @ExceptionHandler(TooManyRequests.class)
    public ProblemDetail handle(TooManyRequests e, HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("Retry-After", String.valueOf(e.retryAfterSeconds()));
        return handle((ApiException) e, request);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handle(MethodArgumentNotValidException e, HttpServletRequest request) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "Validation failed",
                "One or more fields are invalid.", ErrorTypes.VALIDATION_FAILED.toString(), request);
        List<String> errors = e.getBindingResult().getFieldErrors().stream()
                .map(f -> f.getField() + ": " + f.getDefaultMessage())
                .toList();
        problem.setProperty("errors", errors);
        return problem;
    }

    @ExceptionHandler({
        HttpRequestMethodNotSupportedException.class,
        HttpMediaTypeNotSupportedException.class,
        HttpMessageNotReadableException.class,
        MissingServletRequestParameterException.class,
        MethodArgumentTypeMismatchException.class,
        NoResourceFoundException.class
    })
    public ProblemDetail handleBadRequest(Exception e, HttpServletRequest request) {
        HttpStatus status = e instanceof ErrorResponse response
                ? HttpStatus.valueOf(response.getStatusCode().value())
                : HttpStatus.BAD_REQUEST;
        return problem(status, status.getReasonPhrase(),
                "The request could not be handled as sent.",
                ErrorTypes.VALIDATION_FAILED.toString(), request);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ProblemDetail handle(AccessDeniedException e, HttpServletRequest request) {
        return problem(HttpStatus.FORBIDDEN, "Forbidden",
                "You do not have permission to perform this operation.",
                ErrorTypes.FORBIDDEN.toString(), request);
    }

    @ExceptionHandler(IllegalStateException.class)
    public ProblemDetail handle(IllegalStateException e, HttpServletRequest request) {
        log.warn("Rejected request without resolvable tenant context: {}", request.getRequestURI());
        return problem(HttpStatus.UNAUTHORIZED, "No tenant context",
                "The request carried no resolvable tenant context.",
                ErrorTypes.NO_TENANT_CONTEXT.toString(), request);
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception e, HttpServletRequest request) {
        log.error("Unhandled failure on {}", request.getRequestURI(), e);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "Internal error",
                "The request could not be completed.", null, request);
    }

    private ProblemDetail problem(HttpStatus status, String title, String detail,
            String type, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatus(status);
        problem.setTitle(title);
        problem.setDetail(detail);
        if (type != null) {
            problem.setType(java.net.URI.create(type));
        }
        problem.setInstance(java.net.URI.create(request.getRequestURI()));
        problem.setProperty("correlationId", CorrelationId.current());
        return problem;
    }
}
