package com.babu.agentic.common;

import java.time.Instant;
import java.util.Map;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** Single structured error shape for every endpoint: {timestamp,status,code,message}. */
@RestControllerAdvice
public class GlobalExceptionHandler {
  @ExceptionHandler(ApiException.class)
  ResponseEntity<Map<String, Object>> handle(ApiException e) {
    return body(e.status(), e.code(), e.getMessage());
  }

  @ExceptionHandler(MethodArgumentNotValidException.class)
  ResponseEntity<Map<String, Object>> handle(MethodArgumentNotValidException e) {
    String msg =
        e.getBindingResult().getFieldErrors().stream()
            .findFirst()
            .map(f -> f.getField() + " " + f.getDefaultMessage())
            .orElse("Validation failed");
    return body(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", msg);
  }

  // Unknown enum values (e.g. scenario/gate) are client errors, not 500s.
  @ExceptionHandler({
    HttpMessageNotReadableException.class,
    MethodArgumentTypeMismatchException.class
  })
  ResponseEntity<Map<String, Object>> handleBadInput(Exception e) {
    return body(
        HttpStatus.BAD_REQUEST,
        "INVALID_REQUEST",
        "Malformed request or unknown enum value (scenario: GREENFIELD|BROWNFIELD|AMBIGUOUS, gate:"
            + " REQUIREMENTS|DESIGN|RELEASE)");
  }

  @ExceptionHandler(Exception.class)
  ResponseEntity<Map<String, Object>> handle(Exception e) {
    return body(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Unexpected error");
  }

  private ResponseEntity<Map<String, Object>> body(HttpStatus s, String code, String msg) {
    return ResponseEntity.status(s)
        .body(
            Map.of(
                "timestamp",
                Instant.now().toString(),
                "status",
                s.value(),
                "code",
                code,
                "message",
                msg));
  }
}
