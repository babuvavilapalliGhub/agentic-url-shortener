package com.babu.agentic.orchestration;

import com.babu.agentic.common.ApiException;
import java.util.HashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Authenticated approver identities. Gate decisions, halt and resume
 * require an X-Approver-Token header; the token maps to a named person
 * with a governance role. Approver name in a request body is never
 * trusted. Configure via app.governance.approvers=name:role:token,...
 * (demo tokens in application.properties; production would use SSO/OIDC).
 */
@Component
public class ApproverDirectory {
    public record Identity(String name, String role) {}

    private final Map<String, Identity> byToken = new HashMap<>();

    public ApproverDirectory(
            @Value("${app.governance.approvers:}") String configured) {
        for (String entry : configured.split(",")) {
            String[] parts = entry.trim().split(":");
            if (parts.length == 3 && !parts[2].isBlank()) {
                byToken.put(parts[2], new Identity(parts[0], parts[1]));
            }
        }
    }

    public Identity authenticate(String token) {
        Identity identity = token == null ? null : byToken.get(token);
        if (identity == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED",
                    "Valid X-Approver-Token header required");
        }
        return identity;
    }
}
