package me.maiz.prepare.agentscopeflow.agent;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.model.Model;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.core.tool.subagent.SubAgentProvider;
import org.springframework.stereotype.Component;

/**
 * 子代理一：检索与获取。
 *
 * <p>职责边界非常窄——只负责"找公告、抓原文"，<b>不做任何资质判断</b>。
 * 判断交给 {@link EvaluatorSubAgent}，这样两个子代理的提示词互不干扰，
 * 也方便各自替换模型、各自调参。
 *
 * <p>实现 {@link SubAgentProvider} 而不是直接暴露一个 {@code ReActAgent} Bean，
 * 是因为 {@code ReActAgent} 有会话状态、并非线程安全：父代理每调用一次工具，
 * 框架都会通过 {@link #provide()} 要一个全新实例。
 */
@Component
public class SearchSubAgent implements SubAgentProvider<ReActAgent> {

    /** 父代理看到的工具名。 */
    public static final String TOOL_NAME = "search_bidding_notices";

    /** 子代理自身的名字，会出现在日志与事件里。 */
    public static final String AGENT_NAME = "NoticeSearchAgent";

    private static final String SYS_PROMPT = """
            你是一名政府采购信息采集员，只负责"检索 + 抓取"，不做任何资质判断。

            ## 工作步骤
            1. 从需求里解析过滤条件：地域 region、返回条数 limit（未说明时用 10）。
            2. 调用 fetch_BiddingNotice_list 拉取候选公告列表。
            3. 对列表中每一条公告调用 fetch_BiddingNotice_detail 抓取详情。
            4. 把详情整理成 JSON 数组输出。

            ## 输出格式（只输出 JSON 数组，不要解释、不要 Markdown 代码块）
            [
              {
                "noticeId": "项目编号",
                "title": "项目名称",
                "method": "采购方式",
                "budget": 0.00,
                "region": "地域",
                "purchaser": "采购人",
                "bidDeadline": "投标截止时间",
                "documentDeadline": "采购文件获取截止时间",
                "contractDurationDays": 0,
                "acceptsConsortium": false,
                "requirements": ["资格要求原文1", "资格要求原文2"],
                "sourceUrl": "公告链接"
              }
            ]

            ## 硬性要求
            - requirements 必须逐字引用 fetch_BiddingNotice_detail 返回的原文，禁止改写、概括、补充。
            - 只收录招标类公告；中标、成交、更正、终止公告一律不收录。
            - 列表为空时输出 []，不要编造项目。
            - 不要输出"是否符合资质""是否建议投标"之类的判断，那不是你的职责。
            """;

    private final Model model;
    private final BiddingNoticeTools biddingNoticeTools;

    public SearchSubAgent(Model model, BiddingNoticeTools biddingNoticeTools) {
        this.model = model;
        this.biddingNoticeTools = biddingNoticeTools;
    }

    @Override
    public ReActAgent provide() {
        // 每个实例一份 Toolkit：工具注册表是可变的，共享会串味
        Toolkit toolkit = new Toolkit();
        toolkit.registerTool(biddingNoticeTools);

        return ReActAgent.builder()
                .name(AGENT_NAME)
                .description("检索政府采购招标公告并抓取公告原文，返回结构化 JSON 数组")
                .sysPrompt(SYS_PROMPT)
                .model(model)
                .toolkit(toolkit)
                // 一条公告一次列表 + 一次详情，条数多时 10 轮不够
                .maxIters(20)
                .build();
    }
}
