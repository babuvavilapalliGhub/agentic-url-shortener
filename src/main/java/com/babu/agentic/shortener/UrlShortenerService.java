package com.babu.agentic.shortener;

import com.babu.agentic.common.ApiException;
import java.security.SecureRandom;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UrlShortenerService {
  private static final char[] BASE62 =
      "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz".toCharArray();
  private static final int CODE_LENGTH = 7, MAX_COLLISION_RETRIES = 10;
  private final UrlMappingRepository urls;
  private final ClickEventRepository clicks;
  private final SecureRandom random = new SecureRandom();

  public UrlShortenerService(UrlMappingRepository urls, ClickEventRepository clicks) {
    this.urls = urls;
    this.clicks = clicks;
  }

  @Transactional
  public UrlMapping create(String longUrl, String customAlias, Instant expiresAt) {
    UrlValidator.validate(longUrl);
    if (expiresAt != null && !expiresAt.isAfter(Instant.now()))
      throw ApiException.badRequest("INVALID_EXPIRY", "expiresAt must be in the future");
    String code;
    if (customAlias != null && !customAlias.isBlank()) {
      if (urls.existsByCode(customAlias))
        throw ApiException.conflict("ALIAS_TAKEN", "Alias already in use: " + customAlias);
      code = customAlias;
    } else code = generateUniqueCode();
    return urls.save(new UrlMapping(code, longUrl.trim(), Instant.now(), expiresAt));
  }

  /** Base62 with collision retry: 62^7 ~ 3.5 trillion codes, so retries are rare but bounded. */
  private String generateUniqueCode() {
    for (int attempt = 0; attempt < MAX_COLLISION_RETRIES; attempt++) {
      StringBuilder sb = new StringBuilder(CODE_LENGTH);
      for (int i = 0; i < CODE_LENGTH; i++) sb.append(BASE62[random.nextInt(BASE62.length)]);
      if (!urls.existsByCode(sb.toString())) return sb.toString();
    }
    throw new IllegalStateException("Could not allocate a unique code");
  }

  @Transactional
  public UrlMapping resolveAndRecord(String code, String referrer, String userAgent) {
    UrlMapping m =
        urls.findByCode(code)
            .orElseThrow(
                () -> ApiException.notFound("NOT_FOUND", "No short URL for code: " + code));
    if (m.isExpired(Instant.now()))
      throw ApiException.gone("EXPIRED", "Short URL has expired: " + code);
    clicks.save(
        new ClickEvent(
            code,
            Instant.now(),
            referrer == null || referrer.isBlank() ? "direct" : truncate(referrer),
            truncate(userAgent)));
    return m;
  }

  @Transactional(readOnly = true)
  public Dtos.StatsResponse stats(String code) {
    UrlMapping m =
        urls.findByCode(code)
            .orElseThrow(
                () -> ApiException.notFound("NOT_FOUND", "No short URL for code: " + code));
    List<ClickEvent> events = clicks.findByCodeOrderByClickedAtAsc(code);
    Map<LocalDate, Long> byDay =
        events.stream()
            .collect(
                Collectors.groupingBy(
                    e -> LocalDate.ofInstant(e.getClickedAt(), ZoneOffset.UTC),
                    TreeMap::new,
                    Collectors.counting()));
    List<Dtos.ReferrerCount> top =
        events.stream()
            .collect(
                Collectors.groupingBy(
                    e -> e.getReferrer() == null ? "direct" : e.getReferrer(),
                    Collectors.counting()))
            .entrySet()
            .stream()
            .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
            .limit(5)
            .map(e -> new Dtos.ReferrerCount(e.getKey(), e.getValue()))
            .toList();
    return new Dtos.StatsResponse(
        code, m.getLongUrl(), events.size(), byDay, top, m.getCreatedAt(), m.getExpiresAt());
  }

  private String truncate(String s) {
    return s == null ? null : (s.length() > 512 ? s.substring(0, 512) : s);
  }
}
