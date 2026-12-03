package me.maiz.prepare.agentscopedemo.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * 首次启动时把课程自带的 workspace 模板复制到运行目录。
 *
 * <p>只复制不存在的文件：学员改了 `AGENTS.md` 或 `MEMORY.md`，
 * 重启不会被覆盖——这是"工作区是 agent 自己的资产"的直接体现。
 */
@Component
public class WorkspaceInitializer implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(WorkspaceInitializer.class);

    private static final List<String> TEMPLATES =
            List.of(
                    "AGENTS.md",
                    "MEMORY.md",
                    "tools.json",
                    "skills/bid-review/SKILL.md",
                    "subagents/qualification-auditor.md");

    @Value("${app.agentscope.workspace}")
    private String workspace;

    @Override
    public void afterPropertiesSet() throws IOException {
        Path root = Paths.get(workspace).toAbsolutePath().normalize();
        for (String relative : TEMPLATES) {
            Path target = root.resolve(relative);
            if (Files.exists(target)) {
                continue;
            }
            ClassPathResource resource = new ClassPathResource("workspace/" + relative);
            if (!resource.exists()) {
                continue;
            }
            Files.createDirectories(target.getParent());
            try (InputStream in = resource.getInputStream()) {
                Files.copy(in, target);
            }
            log.info("[workspace] 初始化 {} -> {}", relative, target);
        }
    }
}
