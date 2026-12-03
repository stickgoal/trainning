package me.maiz.prepare.agentscopedemo.agent.tools;

import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;

/**
 * 把简报落盘到工作区。
 *
 * <p>这是写操作，所以 {@code readOnly = false}：第 3 章配的 ASK 规则会拦它，
 * 换成 HarnessAgent 后同理——权限是工具箱级别的，不会因为换了 Agent 形态就失效。
 */
@Component
public class ReportTools {

    @Value("${app.agentscope.workspace}")
    private String workspace;


    @Tool(
            name = "save_report",
            description = "把投标简报保存为 Markdown 文件到工作区 reports 目录，返回文件路径。标题会成为文件名。",
            readOnly = false,
            concurrencySafe = false)
    public String saveReport(
            @ToolParam(name = "title", description = "简报标题，如 投标简报-2026-12-01") String title,
            @ToolParam(name = "content", description = "简报正文，Markdown 格式") String content) {
        if (content == null || content.isBlank()) {
            return "保存失败：正文为空。";
        }
        String safeTitle = sanitize(title == null || title.isBlank() ? "投标简报-" + LocalDate.now() : title);
        Path dir = Paths.get(workspace, "reports");
        Path file = dir.resolve(safeTitle + ".md");
        try {
            Files.createDirectories(dir);
            Files.writeString(file, content, StandardCharsets.UTF_8);
            return "已保存：" + file.toAbsolutePath().normalize() + "（" + content.length() + " 字符）";
        } catch (IOException e) {
            return "保存失败：" + e.getMessage();
        }
    }

    private String sanitize(String title) {
        String cleaned = title.trim().replaceAll("[\\\\/:*?\"<>|\\s]+", "-");
        return cleaned.length() > 80 ? cleaned.substring(0, 80) : cleaned;
    }
}
