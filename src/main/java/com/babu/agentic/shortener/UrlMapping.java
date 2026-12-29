package com.babu.agentic.shortener;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(
    name = "url_mapping",
    indexes = @Index(name = "idx_code", columnList = "code", unique = true))
public class UrlMapping {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(nullable = false, unique = true, length = 64)
  private String code;

  @Column(nullable = false, length = 2048)
  private String longUrl;

  @Column(nullable = false)
  private Instant createdAt;

  private Instant expiresAt;

  protected UrlMapping() {}

  public UrlMapping(String code, String longUrl, Instant createdAt, Instant expiresAt) {
    this.code = code;
    this.longUrl = longUrl;
    this.createdAt = createdAt;
    this.expiresAt = expiresAt;
  }

  public boolean isExpired(Instant now) {
    return expiresAt != null && !expiresAt.isAfter(now);
  }

  public String getCode() {
    return code;
  }

  public String getLongUrl() {
    return longUrl;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getExpiresAt() {
    return expiresAt;
  }
}
