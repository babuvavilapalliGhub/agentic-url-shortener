package com.babu.agentic.orchestration;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = "app.orchestration.workspace=target/test-runs-api")
@AutoConfigureMockMvc
class OrchestrationApiTest {
  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;

  @Test
  void startRunAndApproveGatesViaApi() throws Exception {
    String resp =
        mvc.perform(
                post("/api/orchestration/runs")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"scenario\":\"GREENFIELD\",\"requirement\":\"Build a URL shortener\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("WAITING_APPROVAL"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String id = json.readTree(resp).get("id").asText();
    String[] gates = {"REQUIREMENTS", "DESIGN", "RELEASE"};
    String[] tokens = {"demo-po-token", "demo-arch-token", "demo-rm-token"};
    for (int i = 0; i < gates.length; i++) {
      String fp = json.readTree(resp).get("waitingFingerprint").asText();
      resp =
          mvc.perform(
                  post("/api/orchestration/runs/" + id + "/gates/" + gates[i])
                      .header("X-Approver-Token", tokens[i])
                      .contentType(MediaType.APPLICATION_JSON)
                      .content(
                          "{\"approved\":true,\"reason\":\"ok\",\"expectedFingerprint\":\""
                              + fp
                              + "\",\"assumptions\":[\"Q1: internal staff users; success = every"
                              + " link resolves\"]}"))
              .andExpect(status().isOk())
              .andReturn()
              .getResponse()
              .getContentAsString();
    }
    org.junit.jupiter.api.Assertions.assertEquals(
        "COMPLETED", json.readTree(resp).get("status").asText());
    mvc.perform(get("/api/orchestration/runs/" + id + "/metrics"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.successRate").value(1.0));
    mvc.perform(get("/api/orchestration/runs/" + id + "/audit"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].event").value("RUN_CREATED"));
  }

  @Test
  void graphSummaryAndAggregateEndpoints() throws Exception {
    String resp =
        mvc.perform(
                post("/api/orchestration/runs")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"scenario\":\"BROWNFIELD\",\"requirement\":\"Add analytics and expiry to"
                            + " existing shortener\"}"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String id = json.readTree(resp).get("id").asText();
    mvc.perform(get("/api/orchestration/runs/" + id + "/graph"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.criticalPath").isArray())
        .andExpect(jsonPath("$.maxParallelism").isNumber());
    mvc.perform(get("/api/orchestration/runs/" + id + "/summary"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.runId").value(id));
    mvc.perform(get("/api/orchestration/metrics"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalRuns").isNumber());
    mvc.perform(get("/actuator/health")).andExpect(status().isOk());
  }

  @Test
  void gateDecisionRequiresToken() throws Exception {
    String resp =
        mvc.perform(
                post("/api/orchestration/runs")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"scenario\":\"GREENFIELD\",\"requirement\":\"Build a URL shortener\"}"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String id = json.readTree(resp).get("id").asText();
    mvc.perform(
            post("/api/orchestration/runs/" + id + "/gates/REQUIREMENTS")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"approved\":true,\"reason\":\"ok\"}"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void unknownRun404() throws Exception {
    mvc.perform(get("/api/orchestration/runs/nope")).andExpect(status().isNotFound());
  }
}
