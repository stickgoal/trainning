package me.maiz.prepare.agentscopedemo.config;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.Agent;
import io.agentscope.core.agent.RuntimeContext;
import io.agentscope.core.middleware.MiddlewareBase;
import io.agentscope.core.state.AgentStateStore;
import io.agentscope.core.state.JsonFileAgentStateStore;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.extensions.model.openai.OpenAIChatModel;
import me.maiz.prepare.agentscopedemo.agent.AgentFactory;
import me.maiz.prepare.agentscopedemo.agent.BiddingNoticeTools;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Mono;

import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Configuration
public class AppConfig {

    @Bean
    @Qualifier("biddingFinderAgent")
    public ReActAgent biddingFinderAgent(BiddingNoticeTools biddingNoticeTools) {
        return AgentFactory.bidFinderAgent(List.of(deadlineMiddleware()),List.of(biddingNoticeTools),agentStateStore());
    }

    @Bean
    public MiddlewareBase deadlineMiddleware() {
        return AgentFactory.deadlineMiddleware();
    }

    @Bean
    public AgentStateStore agentStateStore(){
        return new JsonFileAgentStateStore(Paths.get(".agentscope/sessions"));
    }
}
