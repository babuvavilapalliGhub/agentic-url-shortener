package com.babu.agentic;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Entry point. One deployable contains two cooperating parts:
 * the URL shortener product and the agentic orchestration layer that
 * plans, executes and governs SDLC work under human approval gates.
 */
@SpringBootApplication
public class AgenticUrlShortenerApplication {
    public static void main(String[] args) {
        SpringApplication.run(AgenticUrlShortenerApplication.class, args);
    }
}
