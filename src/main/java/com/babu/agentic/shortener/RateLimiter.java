package com.babu.agentic.shortener;

import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Per-client token bucket. Simple and dependency-free; a clustered deployment would move this to
 * Redis or the API gateway.
 */
@Component
public class RateLimiter {
  private final int capacity;
  private final double refillPerMs;
  private final ConcurrentHashMap<String, double[]> buckets =
      new ConcurrentHashMap<>(); // [tokens,lastMs]

  public RateLimiter(
      @Value("${app.rate-limit.capacity:30}") int capacity,
      @Value("${app.rate-limit.refill-per-minute:30}") double refillPerMinute) {
    this.capacity = capacity;
    this.refillPerMs = refillPerMinute / 60000.0;
  }

  public synchronized boolean tryAcquire(String client) {
    long now = System.currentTimeMillis();
    double[] b = buckets.computeIfAbsent(client, k -> new double[] {capacity, now});
    b[0] = Math.min(capacity, b[0] + (now - b[1]) * refillPerMs);
    b[1] = now;
    if (b[0] >= 1) {
      b[0] -= 1;
      return true;
    }
    return false;
  }
}
