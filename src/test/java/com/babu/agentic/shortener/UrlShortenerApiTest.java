package com.babu.agentic.shortener;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = "app.orchestration.workspace=target/test-runs")
@AutoConfigureMockMvc
class UrlShortenerApiTest {
  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;

  private String create(String body) throws Exception {
    String resp =
        mvc.perform(post("/api/urls").contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return json.readTree(resp).get("code").asText();
  }

  @Test
  void healthIsUp() throws Exception {
    mvc.perform(get("/api/health"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("UP"));
  }

  @Test
  void createReturns201WithShortUrl() throws Exception {
    mvc.perform(
            post("/api/urls")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"longUrl\":\"https://example.com/page\"}"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.code").isNotEmpty())
        .andExpect(jsonPath("$.shortUrl").isNotEmpty());
  }

  @Test
  void redirectRecordsClickAndStatsShowIt() throws Exception {
    String code = create("{\"longUrl\":\"https://example.com/landing\"}");
    mvc.perform(get("/" + code).header("Referer", "https://news.example.com"))
        .andExpect(status().isFound())
        .andExpect(header().string("Location", "https://example.com/landing"));
    mvc.perform(get("/api/urls/" + code + "/stats"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalClicks").value(1))
        .andExpect(jsonPath("$.topReferrers[0].referrer").value("https://news.example.com"));
  }

  @Test
  void unknownCode404() throws Exception {
    mvc.perform(get("/zzzzzzz"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  void customAliasWorks() throws Exception {
    String code = create("{\"longUrl\":\"https://example.com/x\",\"customAlias\":\"my-alias-1\"}");
    org.junit.jupiter.api.Assertions.assertEquals("my-alias-1", code);
  }

  @Test
  void duplicateAlias409() throws Exception {
    create("{\"longUrl\":\"https://example.com/a\",\"customAlias\":\"dup-alias\"}");
    mvc.perform(
            post("/api/urls")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"longUrl\":\"https://example.com/b\",\"customAlias\":\"dup-alias\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ALIAS_TAKEN"));
  }

  @Test
  void invalidAlias400() throws Exception {
    mvc.perform(
            post("/api/urls")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"longUrl\":\"https://example.com\",\"customAlias\":\"no spaces!\"}"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void privateUrlBlocked() throws Exception {
    mvc.perform(
            post("/api/urls")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"longUrl\":\"http://169.254.169.254/latest/meta-data\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("BLOCKED_URL"));
  }

  @Test
  void nonHttpSchemeRejected() throws Exception {
    mvc.perform(
            post("/api/urls")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"longUrl\":\"file:///etc/passwd\"}"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void pastExpiryRejected() throws Exception {
    mvc.perform(
            post("/api/urls")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"longUrl\":\"https://example.com\",\"expiresAt\":\"2020-01-01T00:00:00Z\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_EXPIRY"));
  }

  @Test
  void expiredLink410() throws Exception {
    String code =
        create(
            "{\"longUrl\":\"https://example.com/soon\",\"customAlias\":\"expiring-1\",\"expiresAt\":\""
                + java.time.Instant.now().plusSeconds(1)
                + "\"}");
    Thread.sleep(1200);
    mvc.perform(get("/" + code))
        .andExpect(status().isGone())
        .andExpect(jsonPath("$.code").value("EXPIRED"));
  }

  @Test
  void statsUnknown404() throws Exception {
    mvc.perform(get("/api/urls/nope123/stats")).andExpect(status().isNotFound());
  }

  @Test
  void blankLongUrl400() throws Exception {
    mvc.perform(
            post("/api/urls").contentType(MediaType.APPLICATION_JSON).content("{\"longUrl\":\"\"}"))
        .andExpect(status().isBadRequest());
  }
}
