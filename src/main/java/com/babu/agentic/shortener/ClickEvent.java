package com.babu.agentic.shortener;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "click_event", indexes = @Index(name = "idx_click_code", columnList = "code"))
public class ClickEvent {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(nullable = false, length = 64)
  private String code;

  @Column(nullable = false)
  private Instant clickedAt;

  @Column(length = 512)
  private String referrer;

  @Column(length = 512)
  private String userAgent;

  protected ClickEvent() {}

  public ClickEvent(String code, Instant clickedAt, String referrer, String userAgent) {
    this.code = code;
    this.clickedAt = clickedAt;
    this.referrer = referrer;
    this.userAgent = userAgent;
  }

  public Instant getClickedAt() {
    return clickedAt;
  }

  public String getReferrer() {
    return referrer;
  }
}
