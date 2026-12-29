package com.babu.agentic.shortener;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class RateLimiterTest {
  @Test
  void allowsUpToCapacity() {
    RateLimiter r = new RateLimiter(3, 0);
    assertTrue(r.tryAcquire("a"));
    assertTrue(r.tryAcquire("a"));
    assertTrue(r.tryAcquire("a"));
  }

  @Test
  void blocksBeyondCapacity() {
    RateLimiter r = new RateLimiter(2, 0);
    r.tryAcquire("a");
    r.tryAcquire("a");
    assertFalse(r.tryAcquire("a"));
  }

  @Test
  void bucketsArePerClient() {
    RateLimiter r = new RateLimiter(1, 0);
    assertTrue(r.tryAcquire("a"));
    assertTrue(r.tryAcquire("b"));
    assertFalse(r.tryAcquire("a"));
  }
}
