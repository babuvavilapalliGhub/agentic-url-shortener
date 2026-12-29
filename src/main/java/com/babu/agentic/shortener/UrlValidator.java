package com.babu.agentic.shortener;

import com.babu.agentic.common.ApiException;
import java.net.URI;
import java.util.Locale;

/**
 * SSRF guard: a shortener must never become a laundering hop into internal infrastructure, so
 * non-http(s) schemes and private, loopback or link-local targets are rejected at creation time.
 */
public final class UrlValidator {
  private UrlValidator() {}

  public static URI validate(String raw) {
    if (raw == null || raw.isBlank())
      throw ApiException.badRequest("INVALID_URL", "longUrl is required");
    URI uri;
    try {
      uri = URI.create(raw.trim());
    } catch (IllegalArgumentException e) {
      throw ApiException.badRequest("INVALID_URL", "longUrl is not a valid URL");
    }
    String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
    if (!scheme.equals("http") && !scheme.equals("https"))
      throw ApiException.badRequest("INVALID_URL", "Only http and https URLs are allowed");
    String host = uri.getHost();
    if (host == null || host.isBlank())
      throw ApiException.badRequest("INVALID_URL", "URL must contain a host");
    if (isPrivateHost(host.toLowerCase(Locale.ROOT)))
      throw ApiException.badRequest(
          "BLOCKED_URL", "URLs pointing to private or loopback addresses are not allowed");
    return uri;
  }

  static boolean isPrivateHost(String host) {
    if (host.equals("localhost")
        || host.endsWith(".local")
        || host.equals("::1")
        || host.startsWith("[::1")) return true;
    String[] p = host.split("\\.");
    if (p.length == 4) {
      try {
        int a = Integer.parseInt(p[0]), b = Integer.parseInt(p[1]);
        return a == 10
            || a == 127
            || a == 0
            || (a == 172 && b >= 16 && b <= 31)
            || (a == 192 && b == 168)
            || (a == 169 && b == 254);
      } catch (NumberFormatException ignored) {
        return false;
      }
    }
    return host.startsWith("fe80:") || host.startsWith("fc") && host.contains(":");
  }
}
