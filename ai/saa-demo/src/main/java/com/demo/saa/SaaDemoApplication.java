package com.demo.saa;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Spring AI Alibaba 1.1.2.3（适配 Spring Boot 3.5.3 / Spring AI 1.1.2）演示工程。
 *
 * <p>包含三部分：
 * <ul>
 *     <li>ReactAgent 基础演示（工具调用 + 多轮记忆 + 流式输出）</li>
 *     <li>Agent Skill 演示（SkillsAgentHook + SKILL.md 渐进式披露）</li>
 *     <li>真实业务场景：电商智能客服 Agent（订单 / 物流 / 退款 / 商品工具 + 售后政策技能）</li>
 * </ul>
 */
@SpringBootApplication
public class SaaDemoApplication {

    public static void main(String[] args) {
        SpringApplication.run(SaaDemoApplication.class, args);
    }
}
