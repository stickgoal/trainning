package me.maiz.prepare.saaagentdemo.tools;

import com.alibaba.cloud.ai.graph.RunnableConfig;
import com.alibaba.cloud.ai.graph.agent.tools.ToolContextConstants;
import lombok.extern.slf4j.Slf4j;
import me.maiz.prepare.saaagentdemo.config.LoggingChatModel;
import org.apache.commons.lang3.builder.ReflectionToStringBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.Optional;


// 用户位置工具 - 使用上下文
@Component
@Slf4j
public class UserLocationTool {

    @Tool(description = "查询用户所在的位置")
    public String getUserLocation(@ToolParam(description = "用户输入") String query, ToolContext toolContext) {
        log.info("【tool】查看用户地址：{},{}", query, ReflectionToStringBuilder.toString(toolContext));
        // 从上下文中获取用户信息
        String userId = "";
        if (toolContext != null && toolContext.getContext() != null) {
            RunnableConfig runnableConfig = (RunnableConfig) toolContext.getContext().get(ToolContextConstants.AGENT_CONFIG_CONTEXT_KEY);
            Optional<Object> userIdObjOptional = runnableConfig.metadata("user_id");
            if (userIdObjOptional.isPresent()) {
                userId = (String) userIdObjOptional.get();
            }
        }
        if (userId == null || userId.isEmpty()) {
            userId = "1";
        }
        return switch (userId) {
            case "1" -> "Beijing";
            case "2" -> "Shanghai";
            case "3" -> "Shenzhen";
            default -> "Florida";
        };
    }

}