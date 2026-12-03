package me.maiz.prepare.agentscopedemo.config;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.middleware.MiddlewareBase;
import io.agentscope.core.state.AgentStateStore;
import io.agentscope.core.state.JsonFileAgentStateStore;
import io.agentscope.harness.agent.HarnessAgent;
import me.maiz.prepare.agentscopedemo.agent.AgentFactory;
import me.maiz.prepare.agentscopedemo.agent.tools.BiddingNoticeTools;
import me.maiz.prepare.agentscopedemo.agent.tools.SubmitBidTools;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Paths;
import java.util.List;

@Configuration
public class AppConfig {

    @Bean
    @Qualifier("biddingFinderAgent")
    public ReActAgent biddingFinderAgent(BiddingNoticeTools biddingNoticeTools, SubmitBidTools submitBidTools) {
        return AgentFactory.bidFinderAgent(
                List.of(deadlineMiddleware()),
                List.of(biddingNoticeTools, submitBidTools),
                agentStateStore());
    }

    public HarnessAgent harnessFinderAgent() {
        return AgentFactory.harnessFinderAgent(
                List.of(deadlineMiddleware()),
                List.of(),
                agentStateStore());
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
