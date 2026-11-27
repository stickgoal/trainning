package me.maiz.prepare.agentscopedemo.controller;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.state.AgentState;
import io.agentscope.core.state.AgentStateStore;
import lombok.extern.slf4j.Slf4j;
import me.maiz.prepare.agentscopedemo.common.ReqUtil;
import me.maiz.prepare.agentscopedemo.dto.ChatResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@RestController
@Slf4j
@RequestMapping("session")
public class ChatHistoryController {
    @Autowired
    private AgentStateStore agentStateStore;

    @Autowired
    private ReActAgent biddingFinderAgent;

    //todo 这个最好自己维护
    @GetMapping("/list")
    public Set<String> sessionList(){
        log.info("sessionList");
        Set<String> strings = agentStateStore.listSessionIds(ReqUtil.getUserId());

        return strings;
    }

    @GetMapping("/{sessionId}")
    public List<ChatResponse> chatHistory(@PathVariable String sessionId){
        log.info("chatHistory:{}", sessionId);
        AgentState agentState = biddingFinderAgent.getAgentState(ReqUtil.getUserId(), sessionId);
        if(agentState == null){
            return List.of();
        }

        return agentState.getContext().stream()
                .map(msg -> ChatResponse.fromMsg(msg, sessionId))
                .filter(r -> "user".equals(r.role()) || "assistant".equals(r.role()) || "bot".equals(r.role()))
                .collect(Collectors.toList());
    }

}