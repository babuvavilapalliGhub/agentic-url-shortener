package com.babu.agentic.shortener;

import com.babu.agentic.common.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.net.URI;
import java.time.Instant;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
public class UrlController {
  private final UrlShortenerService service;
  private final RateLimiter rateLimiter;
  private final String baseUrl;

  public UrlController(
      UrlShortenerService service,
      RateLimiter rateLimiter,
      @Value("${app.base-url:http://localhost:8080}") String baseUrl) {
    this.service = service;
    this.rateLimiter = rateLimiter;
    this.baseUrl = baseUrl.replaceAll("/$", "");
  }

  @PostMapping("/api/urls")
  ResponseEntity<Dtos.CreateUrlResponse> create(
      @Valid @RequestBody Dtos.CreateUrlRequest req, HttpServletRequest http) {
    if (!rateLimiter.tryAcquire(http.getRemoteAddr()))
      throw ApiException.tooMany("Rate limit exceeded; retry shortly");
    UrlMapping m = service.create(req.longUrl(), req.customAlias(), req.expiresAt());
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(
            new Dtos.CreateUrlResponse(
                m.getCode(),
                baseUrl + "/" + m.getCode(),
                m.getLongUrl(),
                m.getCreatedAt(),
                m.getExpiresAt()));
  }

  @GetMapping("/{code:[A-Za-z0-9_-]{3,64}}")
  ResponseEntity<Void> redirect(
      @PathVariable String code,
      @RequestHeader(value = "Referer", required = false) String referrer,
      @RequestHeader(value = "User-Agent", required = false) String userAgent) {
    UrlMapping m = service.resolveAndRecord(code, referrer, userAgent);
    return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(m.getLongUrl())).build();
  }

  @GetMapping("/api/urls/{code}/stats")
  Dtos.StatsResponse stats(@PathVariable String code) {
    return service.stats(code);
  }

  @GetMapping("/api/health")
  Map<String, Object> health() {
    return Map.of("status", "UP", "timestamp", Instant.now().toString());
  }
}
