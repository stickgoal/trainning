package me.maiz.prepare.agentscopedemo.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BidEvaluationResult {

    public enum Level {
        RECOMMENDED("建议投标"),
        RISKY("谨慎评估"),
        BLOCKED("不可投标");

        private final String label;

        Level(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private String noticeId;

    private String noticeTitle;

    private Level level;

    private int score;

    @Builder.Default
    private List<String> reasons = new ArrayList<>();

    @Builder.Default
    private List<String> risks = new ArrayList<>();

    public String toJson() {
        StringBuilder sb = new StringBuilder();
        sb.append("{");
        sb.append("\"noticeId\":\"").append(escape(noticeId)).append("\",");
        sb.append("\"noticeTitle\":\"").append(escape(noticeTitle)).append("\",");
        sb.append("\"level\":\"").append(level.name()).append("\",");
        sb.append("\"levelLabel\":\"").append(level.label()).append("\",");
        sb.append("\"score\":").append(score).append(",");
        sb.append("\"reasons\":[");
        for (int i = 0; i < reasons.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append("\"").append(escape(reasons.get(i))).append("\"");
        }
        sb.append("],");
        sb.append("\"risks\":[");
        for (int i = 0; i < risks.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append("\"").append(escape(risks.get(i))).append("\"");
        }
        sb.append("]}");
        return sb.toString();
    }

    private static String escape(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}