package me.maiz.prepare.saaagentdemo.controller;

import com.alibaba.cloud.ai.graph.RunnableConfig;
import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alibaba.cloud.ai.graph.exception.GraphRunnerException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Slf4j
public class ChatController {
    @Autowired
    private ReactAgent reactAgent;

    @Autowired
    private ReactAgent reactAgentWithSkill;

    @GetMapping("chat")
    public String chat(@RequestParam("message") String message,@RequestParam("userId")String userId) throws GraphRunnerException {
        log.info("聊天：{}", message);
        RunnableConfig runnableConfig = RunnableConfig.builder().threadId(String.valueOf(Thread.currentThread().getId())).addMetadata("user_id", userId).build();
        return reactAgent.call(message,runnableConfig).getText();
    }

    @GetMapping("chatWithSkill")
    public String chatWithSkill(@RequestParam("message") String message,@RequestParam("userId")String userId) throws GraphRunnerException {
        log.info("聊天：{}", message);
        RunnableConfig runnableConfig = RunnableConfig.builder().threadId(String.valueOf(Thread.currentThread().getId())).addMetadata("user_id", userId).build();
        return reactAgentWithSkill.call(message,runnableConfig).getText();
    }


}
