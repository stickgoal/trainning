package me.maiz.prepare.agentscopedemo.agent.tools;

import io.agentscope.core.tool.Toolkit;
import io.agentscope.core.tool.mcp.McpClientBuilder;
import io.agentscope.core.tool.mcp.McpClientWrapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

@Component
@Slf4j
public class BidMcpToolsRegistrar {

    @Value("${app.agentscope.bid_mcp_server}")
    private String BID_MCP_SERVER_URL;
    private final String CLIENT_NAME="bidding_service";
    public static final String QUERY_TOOL = "query_weekly_bid_records";
    public static final String ADD_TOOL = "add_bid_record";

    public void registerInto(Toolkit toolkit) {
        log.info("注册mcp工具");
        McpClientWrapper client = McpClientBuilder.create(CLIENT_NAME)
                .streamableHttpTransport(BID_MCP_SERVER_URL)
                .timeout(Duration.ofSeconds(10))
                .initializationTimeout(Duration.ofSeconds(10))
                .buildSync();

        toolkit.registration()
                .mcpClient(client)
                .enableTools(List.of(QUERY_TOOL, ADD_TOOL))
                .apply();
    }

}
