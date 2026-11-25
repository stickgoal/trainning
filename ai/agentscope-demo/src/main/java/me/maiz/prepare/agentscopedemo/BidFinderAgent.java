package me.maiz.prepare.agentscopedemo;

import io.agentscope.core.ReActAgent;

public class BidFinderAgent {
    public ReActAgent createAgent() {
        ReActAgent agent = ReActAgent.builder()
                .name("BidFinder")
                .sysPrompt("你是政府采购信息采集员")
                .model("deepseek:deepseek-flash")
                .build();

        return agent;
    }
}