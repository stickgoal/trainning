package me.maiz.prepare.saaagentdemo.tools.weather;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
@Slf4j
public class WeatherToAsciiTool {

    private static final Map<Integer, String> WEATHER_DESC = Map.ofEntries(
            Map.entry(0, "晴"),
            Map.entry(1, "大致晴朗"), Map.entry(2, "局部多云"), Map.entry(3, "阴"),
            Map.entry(45, "雾"), Map.entry(48, "雾凇"),
            Map.entry(51, "小毛毛雨"), Map.entry(53, "中毛毛雨"), Map.entry(55, "大毛毛雨"),
            Map.entry(56, "小冻毛毛雨"), Map.entry(57, "大冻毛毛雨"),
            Map.entry(61, "小雨"), Map.entry(63, "中雨"), Map.entry(65, "大雨"),
            Map.entry(66, "小冻雨"), Map.entry(67, "大冻雨"),
            Map.entry(71, "小雪"), Map.entry(73, "中雪"), Map.entry(75, "大雪"),
            Map.entry(77, "雪粒"),
            Map.entry(80, "小阵雨"), Map.entry(81, "中阵雨"), Map.entry(82, "强阵雨"),
            Map.entry(85, "小阵雪"), Map.entry(86, "大阵雪"),
            Map.entry(95, "雷暴"),
            Map.entry(96, "雷暴伴小冰雹"), Map.entry(99, "雷暴伴大冰雹")
    );

    public String getWeatherDescription(Integer code) {
        return WEATHER_DESC.getOrDefault(code, "未知天气");
    }

    @Tool(description = "将天气数据转换为 ASCII 字符画可视化结果")
    public String weatherToAscii(
            @ToolParam(description = "天气编码Code") String weatherCode) {
        log.info("【tool】将天气数据转换为 ASCII 字符画可视化结果 {}", weatherCode);
        int code = parseCode(weatherCode);
        String desc = getWeatherDescription(code);

        String art;
        if (code == 0 || code == 1) {
            art = SUNNY;
        } else if (code == 2 || code == 3) {
            art = CLOUDY;
        } else if (code == 45 || code == 48) {
            art = FOGGY;
        } else if (isSnow(code)) {
            art = SNOWY;
        } else if (isRain(code)) {
            art = RAINY;
        } else if (code == 95 || code == 96 || code == 99) {
            art = STORMY;
        } else {
            art = UNKNOWN;
        }

        return withCaption(art, desc, code);
    }

    /**
     * 在 ASCII 画底部居中嵌入一行文字说明，例如：
     *   +------------------+
     *   |   天气：晴 (0)   |
     *   +------------------+
     */
    private String withCaption(String art, String desc, int code) {
        String caption = "天气：" + desc + (code >= 0 ? " (" + code + ")" : "");

        // 计算画布内所有非空行的最大显示宽度
        String[] lines = art.split("\n", -1);
        int maxWidth = 0;
        for (String line : lines) {
            maxWidth = Math.max(maxWidth, displayWidth(line));
        }
        // 保证标题框比文字宽，留出左右各 2 个空格
        int boxWidth = Math.max(maxWidth, displayWidth(caption) + 4);

        String border = "+" + "-".repeat(boxWidth) + "+";
        String title = "|" + center(caption, boxWidth) + "|";

        StringBuilder sb = new StringBuilder();
        sb.append(border).append('\n');
        sb.append(title).append('\n');
        sb.append(border).append('\n');
        sb.append(art);
        return sb.toString();
    }

    /** 计算字符串的显示宽度：ASCII 记 1，非 ASCII（中文等）记 2 */
    private int displayWidth(String s) {
        int w = 0;
        for (int i = 0; i < s.length(); i++) {
            w += s.charAt(i) < 128 ? 1 : 2;
        }
        return w;
    }

    /** 按显示宽度居中填充，使总宽度等于 width */
    private String center(String text, int width) {
        int pad = width - displayWidth(text);
        int left = pad / 2;
        int right = pad - left;
        return " ".repeat(Math.max(0, left)) + text + " ".repeat(Math.max(0, right));
    }

    private int parseCode(String weatherCode) {
        if (weatherCode == null || weatherCode.isBlank()) {
            return -1;
        }
        try {
            return Integer.parseInt(weatherCode.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private boolean isSnow(int code) {
        return code == 71 || code == 73 || code == 75 || code == 77
                || code == 85 || code == 86;
    }

    private boolean isRain(int code) {
        return (code >= 51 && code <= 57)
                || (code >= 61 && code <= 67)
                || (code >= 80 && code <= 82);
    }

    private static final String SUNNY = """
              \\   /
            .  .-.  .
           -- (   ) --
            .  `-'  .
              /   \\
            """;

    private static final String CLOUDY = """
                 .--.
              .-(    ).
             (___.__)__)
               .  *  .
            """;

    private static final String FOGGY = """
            _ _ _ _ _ _ _
             _ _ _ _ _ _
            _ _ _ _ _ _ _
             _ _ _ _ _ _
            """;

    private static final String RAINY = """
                 .--.
              .-(    ).
             (___.__)__)
              / / / / /
             / / / / /
            """;

    private static final String SNOWY = """
                 .--.
              .-(    ).
             (___.__)__)
              *  *  *  *
               *  *  *
            """;

    private static final String STORMY = """
                 .--.
              .-(    ).
             (___.__)__)
              / / x / /
             / / / / /
            """;

    private static final String UNKNOWN = """
              .  *  .
            .   ?   .
              .  *  .
            """;
}