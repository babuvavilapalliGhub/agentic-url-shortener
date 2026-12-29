package com.babu.agentic.shortener;

import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;

public final class Dtos {
  private Dtos() {}

  public record CreateUrlRequest(
      @NotBlank @Size(max = 2048) String longUrl,
      @Pattern(
              regexp = "^[A-Za-z0-9_-]{3,32}$",
              message = "must be 3-32 chars of letters, digits, - or _")
          String customAlias,
      Instant expiresAt) {}

  public record CreateUrlResponse(
      String code, String shortUrl, String longUrl, Instant createdAt, Instant expiresAt) {}

  public record StatsResponse(
      String code,
      String longUrl,
      long totalClicks,
      Map<LocalDate, Long> clicksByDay,
      List<ReferrerCount> topReferrers,
      Instant createdAt,
      Instant expiresAt) {}

  public record ReferrerCount(String referrer, long clicks) {}
}
