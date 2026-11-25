package com.demo.saa.workflow;

import com.demo.saa.workflow.conditional.ConditionalRoutingFlowAgent;
import com.demo.saa.workflow.hitl.HumanInTheLoopRefundAgent;
import com.demo.saa.workflow.loop.LogisticsPollLoopAgent;
import com.demo.saa.workflow.parallel.ParallelFulfillmentAgent;
import com.demo.saa.workflow.planexecute.PlanExecuteRefundAgent;
import com.demo.saa.workflow.sequential.SequentialOrderFlowAgent;
import com.demo.saa.workflow.supervisor.SupervisorDispatchAgent;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 工作流装配配置：七种工作流全部注册为 Bean，并汇总成目录供控制器使用。
 *
 * <p>与裸图版的区别：每个工作流是「Agent」而非「CompiledGraph」——
 * 预置模式（顺序/并行）直接用 SAA 的 Flow Agent；条件/循环/Plan-Execute 用
 * 自定义 {@code FlowAgent}；Supervisor 用 {@code ReactAgent + AgentTool}；
 * HITL 用 {@code ReactAgent + HumanInTheLoopHook}。
 */
@Configuration
public class WorkflowConfig {

    @Bean
    public SequentialOrderFlowAgent sequentialOrderFlowAgent(ChatModel chatModel) throws Exception {
        return new SequentialOrderFlowAgent(chatModel);
    }

    @Bean
    public ConditionalRoutingFlowAgent conditionalRoutingFlowAgent(ChatModel chatModel) throws Exception {
        return ConditionalRoutingFlowAgent.demo(chatModel);
    }

    @Bean
    public LogisticsPollLoopAgent logisticsPollLoopAgent(ChatModel chatModel) throws Exception {
        return LogisticsPollLoopAgent.demo(chatModel);
    }

    @Bean
    public SupervisorDispatchAgent supervisorDispatchAgent(ChatModel chatModel) throws Exception {
        return new SupervisorDispatchAgent(chatModel);
    }

    @Bean
    public PlanExecuteRefundAgent planExecuteRefundAgent(ChatModel chatModel) throws Exception {
        return PlanExecuteRefundAgent.demo(chatModel);
    }

    @Bean
    public ParallelFulfillmentAgent parallelFulfillmentAgent(ChatModel chatModel) throws Exception {
        return new ParallelFulfillmentAgent(chatModel);
    }

    @Bean
    public HumanInTheLoopRefundAgent humanInTheLoopRefundAgent(ChatModel chatModel) throws Exception {
        return new HumanInTheLoopRefundAgent(chatModel);
    }

    /** 工作流目录：name → 工作流实例。 */
    @Bean
    public Map<String, WorkflowDemo> workflowCatalog(
            SequentialOrderFlowAgent sequential,
            ConditionalRoutingFlowAgent conditional,
            LogisticsPollLoopAgent loop,
            SupervisorDispatchAgent supervisor,
            PlanExecuteRefundAgent planExecute,
            ParallelFulfillmentAgent parallel,
            HumanInTheLoopRefundAgent hitl) {
        Map<String, WorkflowDemo> catalog = new LinkedHashMap<>();
        catalog.put(SequentialOrderFlowAgent.NAME, sequential);
        catalog.put(ConditionalRoutingFlowAgent.NAME, conditional);
        catalog.put(LogisticsPollLoopAgent.NAME, loop);
        catalog.put(SupervisorDispatchAgent.NAME, supervisor);
        catalog.put(PlanExecuteRefundAgent.NAME, planExecute);
        catalog.put(ParallelFulfillmentAgent.NAME, parallel);
        catalog.put(HumanInTheLoopRefundAgent.NAME, hitl);
        return catalog;
    }
}
