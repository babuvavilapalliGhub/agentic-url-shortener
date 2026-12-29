package com.babu.agentic.shortener;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(
    properties = {
      "app.rate-limit.capacity=2",
      "app.rate-limit.refill-per-minute=0",
      "app.orchestration.workspace=target/test-runs-rl"
    })
@AutoConfigureMockMvc
class RateLimitApiTest {
  @Autowired MockMvc mvc;

  @Test
  void thirdCreateIs429() throws Exception {
    String body = "{\"longUrl\":\"https://example.com/rl\"}";
    mvc.perform(post("/api/urls").contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isCreated());
    mvc.perform(post("/api/urls").contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isCreated());
    mvc.perform(post("/api/urls").contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isTooManyRequests());
  }
}
