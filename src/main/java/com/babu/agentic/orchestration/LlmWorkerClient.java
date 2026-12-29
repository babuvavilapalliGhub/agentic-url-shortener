package com.babu.agentic.orchestration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Optional LLM backing for specialist workers. When {@code app.llm.api-key} is configured, each
 * worker asks an OpenAI-compatible chat endpoint to review/extend its deterministic artifact and
 * the model's contribution is appended with clear attribution. Without a key (default, and in
 * tests/CI) workers stay deterministic, so the prototype runs offline and reproducibly. The engine
 * contract is unchanged either way: evidence and exit gates still decide pass/fail, never the
 * model's say-so.
 */
@Component
public class LlmWorkerClient {
  private static final Logger log = LoggerFactory.getLogger(LlmWorkerClient.class);

  private final String apiKey;
  private final String baseUrl;
  private final String model;
  private final HttpClient http =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

  public LlmWorkerClient(
      @Value("${app.llm.api-key:}") String apiKey,
      @Value("${app.llm.base-url:https://api.openai.com/v1}") String baseUrl,
      @Value("${app.llm.model:gpt-4o-mini}") String model) {
    this.apiKey = apiKey == null ? "" : apiKey.trim();
    this.baseUrl = baseUrl;
    this.model = model;
  }

  public boolean enabled() {
    return !apiKey.isBlank();
  }

  /** Returns the model's review text, or empty when disabled/unreachable (never fails a node). */
  public Optional<String> review(String role, String requirement, String artifactExcerpt) {
    if (!enabled()) return Optional.empty();
    try {
      String prompt =
          "You are the "
              + role
              + " agent in a governed SDLC workflow. Requirement: "
              + requirement
              + "\nReview this artifact excerpt, list risks and concrete improvements in"
              + " under 200 words:\n"
              + artifactExcerpt.substring(0, Math.min(2000, artifactExcerpt.length()));
      String body =
          new ObjectMapper()
              .writeValueAsString(
                  Map.of(
                      "model",
                      model,
                      "messages",
                      java.util.List.of(Map.of("role", "user", "content", prompt))));
      HttpRequest req =
          HttpRequest.newBuilder(URI.create(baseUrl + "/chat/completions"))
              .timeout(Duration.ofSeconds(30))
              .header("Authorization", "Bearer " + apiKey)
              .header("Content-Type", "application/json")
              .POST(HttpRequest.BodyPublishers.ofString(body))
              .build();
      HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
      if (resp.statusCode() / 100 != 2) {
        log.warn("LLM worker call returned {}", resp.statusCode());
        return Optional.empty();
      }
      return Optional.ofNullable(extractContent(resp.body()));
    } catch (Exception e) {
      log.warn("LLM worker call failed (continuing deterministically): {}", e.toString());
      return Optional.empty();
    }
  }

  static String extractContent(String json) {
    try {
      JsonNode content =
          new ObjectMapper().readTree(json).path("choices").path(0).path("message").path("content");
      return content.isMissingNode() || content.isNull() ? null : content.asText();
    } catch (Exception e) {
      return null;
    }
  }
}
