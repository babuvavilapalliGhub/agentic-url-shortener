package com.babu.agentic.shortener;

import static org.junit.jupiter.api.Assertions.*;

import com.babu.agentic.common.ApiException;
import org.junit.jupiter.api.Test;

class UrlValidatorTest {
  @Test
  void acceptsHttps() {
    assertEquals("example.com", UrlValidator.validate("https://example.com/a").getHost());
  }

  @Test
  void acceptsHttp() {
    assertNotNull(UrlValidator.validate("http://example.com"));
  }

  @Test
  void rejectsFtp() {
    assertThrows(ApiException.class, () -> UrlValidator.validate("ftp://example.com/f"));
  }

  @Test
  void rejectsJavascriptScheme() {
    assertThrows(ApiException.class, () -> UrlValidator.validate("javascript:alert(1)"));
  }

  @Test
  void rejectsLocalhost() {
    assertThrows(ApiException.class, () -> UrlValidator.validate("http://localhost:8080/admin"));
  }

  @Test
  void rejectsLoopbackIp() {
    assertThrows(ApiException.class, () -> UrlValidator.validate("http://127.0.0.1/admin"));
  }

  @Test
  void rejectsPrivate10() {
    assertThrows(ApiException.class, () -> UrlValidator.validate("http://10.0.0.5/"));
  }

  @Test
  void rejectsPrivate192() {
    assertThrows(ApiException.class, () -> UrlValidator.validate("http://192.168.1.1/"));
  }

  @Test
  void rejectsPrivate172() {
    assertThrows(ApiException.class, () -> UrlValidator.validate("http://172.16.0.9/"));
  }

  @Test
  void allowsPublic172() {
    assertNotNull(UrlValidator.validate("http://172.32.0.9/"));
  }

  @Test
  void rejectsBlank() {
    assertThrows(ApiException.class, () -> UrlValidator.validate(" "));
  }

  @Test
  void rejectsMissingHost() {
    assertThrows(ApiException.class, () -> UrlValidator.validate("https:///path"));
  }
}
