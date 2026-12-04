package me.maiz.prepare.agentscopedemo.config;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.middleware.MiddlewareBase;
import io.agentscope.core.state.AgentStateStore;
import io.agentscope.core.state.JsonFileAgentStateStore;
import io.agentscope.harness.agent.HarnessAgent;
import me.maiz.prepare.agentscopedemo.agent.AgentFactory;
import me.maiz.prepare.agentscopedemo.agent.tools.*;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Paths;
import java.util.List;

@Configuration
public class AppConfig {

    @Value("${app.agentscope.workspace}")
    private String workspace;

    @Bean
    @Qualifier("biddingFinderAgent")
    public ReActAgent biddingFinderAgent(BiddingNoticeTools biddingNoticeTools
                                         ,CompanyProfileTools companyProfileTools, BidMcpToolsRegistrar toolRegistrar) {
        return AgentFactory.bidFinderAgent(
                List.of(deadlineMiddleware()),
                List.of(biddingNoticeTools, companyProfileTools),
                agentStateStore(),
                toolRegistrar);
    }

    @Bean
    public HarnessAgent harnessFinderAgent(BiddingNoticeTools biddingNoticeTools, ReportTools reportTools, CompanyProfileTools companyProfileTools, BidMcpToolsRegistrar toolRegistrar) {
        return AgentFactory.harnessFinderAgent(
                List.of(deadlineMiddleware()),
                List.of(biddingNoticeTools, reportTools, companyProfileTools),
                agentStateStore(),
                toolRegistrar,
                workspace);
    }

    @Bean
    public MiddlewareBase deadlineMiddleware() {
        return AgentFactory.deadlineMiddleware();
    }

    @Bean
    public AgentStateStore agentStateStore() {
        return new JsonFileAgentStateStore(Paths.get(".agentscope/sessions"));
    }
}