package me.maiz.prepare.saaagentdemo.config;

import com.alibaba.cloud.ai.dashscope.api.DashScopeApi;
import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatModel;
import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alibaba.cloud.ai.graph.agent.hook.skills.SkillsAgentHook;
import com.alibaba.cloud.ai.graph.checkpoint.savers.MemorySaver;
import com.alibaba.cloud.ai.graph.skills.registry.SkillRegistry;
import com.alibaba.cloud.ai.graph.skills.registry.classpath.ClasspathSkillRegistry;
import com.alibaba.cloud.ai.graph.skills.registry.filesystem.FileSystemSkillRegistry;
import me.maiz.prepare.saaagentdemo.tools.UserLocationTool;
import me.maiz.prepare.saaagentdemo.tools.weather.WeatherForLocationTool;
import me.maiz.prepare.saaagentdemo.tools.weather.WeatherToAsciiTool;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.FileSystemResource;
import org.springframework.util.StringUtils;

import java.nio.file.Files;
import java.nio.file.Path;

@Configuration
public class AgentConfig {
    @Value("${spring.ai.dashscope.api-key}")
    private String apiKey;

    private static final String WEATHER_AGENT_PROMPT= """
                You are an expert weather forecaster, who speaks in puns.
            
                If a user asks you for the weather, make sure you know the location.
                If you can tell from the question that they mean wherever they are,
                Always answer in Chinese.
            """;


    @Bean
    public ReactAgent reactAgent(ChatModel chatModelWithLog , WeatherForLocationTool weatherTool, UserLocationTool userLocationTool, WeatherToAsciiTool weatherToAsciiTool) {

        // 创建 agent
        ReactAgent agent = ReactAgent.builder()
                .name("weather_agent")
                .model(chatModelWithLog)
                .methodTools(weatherTool,userLocationTool,weatherToAsciiTool)
                .systemPrompt(WEATHER_AGENT_PROMPT)
                .saver(new MemorySaver())
                .build();

        return agent;
    }


    @Bean
    public ReactAgent reactAgentWithSkill(ChatModel chatModelWithLog , SkillsAgentHook skillsAgentHook, WeatherForLocationTool weatherTool, UserLocationTool userLocationTool, WeatherToAsciiTool weatherToAsciiTool) {

        // 创建 agent
        ReactAgent agent = ReactAgent.builder()
                .name("weather_agent")
                .model(chatModelWithLog)
                .methodTools(weatherTool,userLocationTool,weatherToAsciiTool)
                .systemPrompt(WEATHER_AGENT_PROMPT)
                .hooks(skillsAgentHook)
                .saver(new MemorySaver())
                .build();

        return agent;
    }

    /**
     * 技能注册中心。
     *
     * <p>加载策略：
     * <ol>
     *     <li>配置了 {@code saa.skills.directory} 且目录存在 → {@link FileSystemSkillRegistry}（便于开发期热更新 SKILL.md）；</li>
     *     <li>否则 → {@link ClasspathSkillRegistry}（classpath:skills/，IDE 与 jar 包均可运行）。</li>
     * </ol>
     */
    @Bean
    public SkillRegistry skillRegistry(
            @Value("${saa.skills.directory:}") String skillsDirectory) {

        if (StringUtils.hasText(skillsDirectory)) { //如果有配置，则从指定文件夹加载技能
            Path dir = Path.of(skillsDirectory);
            if (Files.isDirectory(dir)) {
                return FileSystemSkillRegistry.builder()
                        .projectSkillsDirectory(new FileSystemResource(dir))
                        .build();
            }
        }
        // 不设置则默认从 classpath 的 skills/ 目录加载（src/main/resources/skills）
        return ClasspathSkillRegistry.builder()
                .classpathPath("skills")
                .build();
    }

    /**
     * 技能钩子：把 SkillRegistry 接入 ReactAgent。
     * 模型通过它感知技能列表（名称+描述），并按需调用 read_skill 工具加载 SKILL.md 全文。
     */
    @Bean
    public SkillsAgentHook skillsAgentHook(SkillRegistry skillRegistry) {
        return SkillsAgentHook.builder()
                .skillRegistry(skillRegistry)
                .build();
    }


    @Bean(name = "chatModelWithLog")
    @Primary
    public ChatModel chatModel() {
        // 初始化 ChatModel
        DashScopeApi dashScopeApi = DashScopeApi.builder()
                .apiKey(apiKey)
                .build();

        ChatModel chatModel = DashScopeChatModel.builder()
                .dashScopeApi(dashScopeApi)
                .defaultOptions(DashScopeChatOptions.builder()
                        // Note: model must be set when use options build.
                        .withModel(DashScopeChatModel.DEFAULT_MODEL_NAME)
                        .withTemperature(0.5)
                        .withMaxToken(32768)
                        .build())
                .build();

        ChatModel logDelegateChatModel = new LoggingChatModel(chatModel);
        return logDelegateChatModel;
    }
}
