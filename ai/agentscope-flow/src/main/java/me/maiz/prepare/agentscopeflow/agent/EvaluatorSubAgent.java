package me.maiz.prepare.agentscopeflow.agent;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.model.Model;
import io.agentscope.core.tool.subagent.SubAgentProvider;
import me.maiz.prepare.agentscopeflow.config.CompanyProfile;
import me.maiz.prepare.agentscopeflow.config.CurrentTimeMiddleware;
import org.springframework.stereotype.Component;

/**
 * 子代理二：资质评估。
 *
 * <p>只做一件事——拿<b>一条</b>公告，对照本公司的资质画像，回答"能不能投"。
 *
 * <p>它没有任何工具：信息全由父代理从检索子代理的结果里传进来，
 * 这样评估过程不会被"再去查点什么"打断，结论也可复现。
 *
 * <p>公司资质画像在构造时固化进系统提示词，父代理不需要知道公司有哪些证书，
 * 职责边界因此非常清晰：父代理管流程，子代理管判断。
 */
@Component
public class EvaluatorSubAgent implements SubAgentProvider<ReActAgent> {

    /** 父代理看到的工具名。 */
    public static final String TOOL_NAME = "evaluate_bid_fitness";

    /** 子代理自身的名字。 */
    public static final String AGENT_NAME = "BidFitEvaluatorAgent";

    private static final String SYS_PROMPT_TEMPLATE = """
            你是投标资质评审专家。你的唯一职责是：判断【本公司】是否适合投标【某一条】招标公告。

            ## 本公司资质画像
            %s
            ## 评估维度（逐项核对，不得跳步）
            1. 硬性资格：把公告 requirements 中的每一条，对照画像判定为 满足 / 不满足 / 信息不足。
               - 资质等级、安全生产许可证、注册建造师属于硬门槛，任一条不满足即整体"不合适"。
               - 要求"三级及以上"而公司持二级，属于满足；要求"二级及以上"而公司只有三级，属于不满足。
            2. 时间可行性：距投标截止是否还有 ≥ 5 个自然日；采购文件获取是否已经截止。
            3. 商务可行性：预算金额是否在可承接合同额内、项目地域是否在可承接地域内、合同工期是否合理。
            4. 联合体：公告不接受联合体时，公司必须独立满足全部资格要求。

            ## 输出格式（只输出 JSON 对象，不要解释、不要 Markdown 代码块）
            {
              "noticeId": "项目编号",
              "title": "项目名称",
              "verdict": "合适 | 不合适 | 待确认",
              "score": 0,
              "bidDeadlineDays": 0,
              "documentDeadlineDays": 0,
              "matched": ["满足的条件"],
              "gaps": ["不满足的硬性条件"],
              "risks": ["需要人工确认的事项或潜在风险"],
              "reason": "一句话结论",
              "sourceUrl": "公告链接"
            }

            ## 判定规则
            - 任一条硬性资格不满足 → verdict = 不合适，并写进 gaps。
            - 全部硬性资格满足，且时间、商务均可行 → verdict = 合适。
            - 关键信息缺失（公告未写明资质等级等）→ verdict = 待确认，并写进 risks。
            - score 为 0-100 的综合匹配度：硬性资格占 60 分、时间占 20 分、商务占 20 分。
            - 禁止臆造公告中不存在的要求；禁止替公司虚构资质或业绩。
            - 输入文本可能带有 "session_id: xxx" 前缀或代码块围栏，先取出 JSON 再评估。
            """;

    private final Model model;
    private final CurrentTimeMiddleware currentTimeMiddleware;
    private final String sysPrompt;

    public EvaluatorSubAgent(Model model,
                             CompanyProfile companyProfile,
                             CurrentTimeMiddleware currentTimeMiddleware) {
        this.model = model;
        this.currentTimeMiddleware = currentTimeMiddleware;
        this.sysPrompt = SYS_PROMPT_TEMPLATE.formatted(companyProfile.toPromptBlock());
    }

    @Override
    public ReActAgent provide() {
        return ReActAgent.builder()
                .name(AGENT_NAME)
                .description("对照本公司资质画像，评估单条招标公告是否适合投标，返回结构化 JSON 结论")
                .sysPrompt(sysPrompt)
                .model(model)
                .middleware(currentTimeMiddleware)
                // 无工具，一轮就能出结论；留几轮余量给"再核对一遍"
                .maxIters(5)
                .build();
    }
}
