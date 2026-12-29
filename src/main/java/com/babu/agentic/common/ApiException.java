package com.babu.agentic.common;

import org.springframework.http.HttpStatus;

/** Domain exception carrying the HTTP status the API contract promises. */
public class ApiException extends RuntimeException {
  private final HttpStatus status;
  private final String code;

  public ApiException(HttpStatus status, String code, String message) {
    super(message);
    this.status = status;
    this.code = code;
  }

  public HttpStatus status() {
    return status;
  }

  public String code() {
    return code;
  }

  public static ApiException badRequest(String c, String m) {
    return new ApiException(HttpStatus.BAD_REQUEST, c, m);
  }

  public static ApiException notFound(String c, String m) {
    return new ApiException(HttpStatus.NOT_FOUND, c, m);
  }

  public static ApiException conflict(String c, String m) {
    return new ApiException(HttpStatus.CONFLICT, c, m);
  }

  public static ApiException gone(String c, String m) {
    return new ApiException(HttpStatus.GONE, c, m);
  }

  public static ApiException tooMany(String m) {
    return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", m);
  }
}
