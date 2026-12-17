package com.arunmano.opspilot.web;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.execution.ToolExecutionException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * One place that turns exceptions into safe HTTP responses.
 * Rule: full details go to the server log with an errorId; the client gets only
 * a generic message and the errorId. Exception messages are never returned.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** A tool threw and nothing at the tool boundary handled it: dependency failure, so 503. */
    @ExceptionHandler(ToolExecutionException.class)
    public ProblemDetail handleToolFailure(ToolExecutionException ex) {
        String errorId = newErrorId();
        String tool = ex.getToolDefinition() != null ? ex.getToolDefinition().name() : "unknown";
        log.error("Unhandled tool failure errorId={} tool={}", errorId, tool, ex);

        ProblemDetail pd = ProblemDetail.forStatusAndDetail(
                HttpStatus.SERVICE_UNAVAILABLE,
                "A backend dependency is temporarily unavailable. Please try again later.");
        pd.setTitle("Dependency unavailable");
        pd.setProperty("errorId", errorId);
        return pd;
    }

    /** Safety net for anything unexpected: our bug, so 500. */
    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception ex) {
        String errorId = newErrorId();
        log.error("Unexpected error errorId={}", errorId, ex);

        ProblemDetail pd = ProblemDetail.forStatusAndDetail(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "Something went wrong on our side.");
        pd.setTitle("Internal error");
        pd.setProperty("errorId", errorId);
        return pd;
    }

    /** Body missing or not valid JSON: the client's fault, so 400, with a clean message. */
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException ex, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        log.warn("Malformed request body: {}", ex.getMostSpecificCause().getMessage());

        ProblemDetail pd = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                "Request body is missing or is not valid JSON.");
        pd.setTitle("Malformed request");
        return ResponseEntity.badRequest().body(pd);
    }

    private static String newErrorId() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}