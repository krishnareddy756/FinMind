package com.finmind.spike.indmoney;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.ai.mcp.client.common.autoconfigure.properties.McpClientCommonProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;

/**
 * Verifies Spring AI 2.1.0 MCP Client starter compatibility on Spring Boot 4.2.0
 * and enforces BR-02 / MCP-03 read-only scope & tool allowlist guardrails.
 * Live INDmoney OAuth authorization is intentionally NOT performed without explicit approval.
 */
@SpringBootTest
class IndmoneyMcpCompatibilityTest {

    @Autowired
    private ApplicationContext context;

    @Autowired
    private McpClientCommonProperties mcpProperties;

    @Test
    void springAiMcpClientAutoConfigLoadsOnSpringBoot42() {
        assertThat(context).isNotNull();
        assertThat(mcpProperties.isEnabled()).isTrue();
        assertThat(mcpProperties.isInitialized()).isFalse();
        assertThat(mcpProperties.getType()).isEqualTo(McpClientCommonProperties.ClientType.SYNC);
    }

    @Test
    void readOnlyScopeFilterStripsInsightsWriteFromIndmoneyAdvertisedScopes() {
        // Exact scopes observed live on https://mcp.indmoney.com/.well-known/oauth-authorization-server (2026-12-10)
        List<String> advertised = List.of("portfolio:read", "market:read", "insights:write");

        List<String> requested = ReadOnlyMcpPolicy.filterPermittedScopes(advertised);

        assertThat(requested)
                .containsExactlyInAnyOrder("portfolio:read", "market:read")
                .doesNotContain("insights:write");
    }

    @Test
    void readOnlyAllowlistBlocksWriteOrUnlistedTools() {
        Set<String> allowlist = Set.of("get_holdings", "get_mutual_funds", "get_us_stocks");

        assertThat(ReadOnlyMcpPolicy.isToolAllowedReadOnly("get_holdings", allowlist)).isTrue();
        assertThat(ReadOnlyMcpPolicy.isToolAllowedReadOnly("place_order", allowlist)).isFalse();
        assertThat(ReadOnlyMcpPolicy.isToolAllowedReadOnly("write_insight", Set.of("write_insight"))).isFalse();
        assertThat(ReadOnlyMcpPolicy.isToolAllowedReadOnly("unlisted_read_tool", allowlist)).isFalse();
    }

    @Test
    @Disabled("BLOCKED: Requires explicit owner approval for live INDmoney OAuth authorization and commercial multi-tenant ToS confirmation")
    void liveIndmoneyMcpToolsDiscoveryAndPayloadMapping() {
        // Intentionally disabled until OAuth DCR redirect_uri policy, commercial ToS,
        // and user-approved test-account authorization are confirmed.
    }
}
