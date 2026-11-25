package com.demo.saa.workflow;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 工作流公共工具：输入序列化、输出规整、状态读取。
 *
 * <p>高级封装版的节点是 LLM Agent，节点间通过 {@code OverAllState} 的
 * {@code outputKey} 传值；本类负责把 REST 层的 Map 输入转成 Agent 的
 * 字符串输入（JSON），以及把最终 State 转成对前端友好的 Map。
 */
public final class WorkflowSupport {

    /** State 里存放执行轨迹的键（各工作流约定一致，便于前端统一展示）。 */
    public static final String KEY_TRACE = "trace";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private WorkflowSupport() {
    }

    /** 把输入 Map 序列化为 JSON 字符串，作为 Flow Agent 的输入。 */
    public static String toJsonInput(Map<String, Object> input) {
        try {
            return MAPPER.writeValueAsString(input == null ? Map.of() : input);
        } catch (Exception e) {
            throw new IllegalArgumentException("输入序列化失败: " + e.getMessage(), e);
        }
    }

    /** 读取字符串状态，带默认值。 */
    public static String str(OverAllState state, String key, String defaultValue) {
        Object v = state.data().get(key);
        return v == null ? defaultValue : String.valueOf(v);
    }

    /** 读取整数状态，带默认值。 */
    public static int integer(OverAllState state, String key, int defaultValue) {
        Object v = state.data().get(key);
        if (v instanceof Number n) {
            return n.intValue();
        }
        if (v instanceof String s) {
            try {
                return Integer.parseInt(s);
            } catch (NumberFormatException ignore) {
                // fall through
            }
        }
        return defaultValue;
    }

    /** 读取数值状态，带默认值。 */
    public static double num(OverAllState state, String key, double defaultValue) {
        Object v = state.data().get(key);
        if (v instanceof Number n) {
            return n.doubleValue();
        }
        if (v instanceof String s) {
            try {
                return Double.parseDouble(s);
            } catch (NumberFormatException ignore) {
                // fall through
            }
        }
        return defaultValue;
    }

    /** 读取字符串列表状态。 */
    @SuppressWarnings("unchecked")
    public static List<String> strList(OverAllState state, String key) {
        Object v = state.data().get(key);
        if (v instanceof List<?> list) {
            return (List<String>) list;
        }
        return List.of();
    }

    /**
     * 把 OverAllState 规整为对前端友好的 Map：
     * 保留全部数据键，剔除框架内部键（messages / _graph_execution_id_ 等），
     * 追加 summary（各 outputKey 的拼接，便于接口一次性返回）。
     */
    public static Map<String, Object> present(OverAllState state) {
        Map<String, Object> out = new LinkedHashMap<>();
        state.data().forEach((k, v) -> {
            if (!k.startsWith("_") && !"messages".equals(k)) {
                out.put(k, v);
            }
        });
        return out;
    }
}
