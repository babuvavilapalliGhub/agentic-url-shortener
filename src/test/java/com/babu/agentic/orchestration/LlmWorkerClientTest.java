package com.babu.agentic.orchestration;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class LlmWorkerClientTest {
  @Test
  void disabledWithoutKeyAndNeverFailsNode() {
    LlmWorkerClient client = new LlmWorkerClient("", "https://example.invalid/v1", "m");
    assertFalse(client.enabled());
    assertTrue(client.review("architect", "req", "artifact").isEmpty());
  }

  @Test
  void extractsContentFromChatCompletionJson() {
    String json = "{\"choices\":[{\"message\":{\"content\":\"line1\\nline2 \\\"q\\\"\"}}]}";
    assertEquals("line1\nline2 \"q\"", LlmWorkerClient.extractContent(json));
    assertNull(LlmWorkerClient.extractContent("{}"));
  }
}
