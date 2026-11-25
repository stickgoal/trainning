package com.demo.saa.agent.tools;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * ReactAgent 基础演示用的简单工具（与业务无关，用于演示「模型自主决定何时调用工具」）。
 */
@Component
public class DemoTools {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Tool(description = "获取当前系统时间，返回 yyyy-MM-dd HH:mm:ss 格式。")
    public String getCurrentTime() {
        return LocalDateTime.now().format(FORMATTER);
    }

    @Tool(description = "计算一个数学表达式的值，支持加减乘除和括号，例如：(3+5)*2/4。")
    public String calculate(@ToolParam(description = "数学表达式，只允许数字和 + - * / ( ) 字符") String expression) {
        try {
            double result = new ExpressionParser(expression).parse();
            if (result == Math.rint(result)) {
                return expression + " = " + (long) result;
            }
            return expression + " = " + result;
        } catch (RuntimeException e) {
            return "表达式无法计算：" + e.getMessage();
        }
    }

    /**
     * 极简递归下降表达式解析器（仅支持 + - * / 与括号），避免引入脚本引擎。
     */
    static class ExpressionParser {

        private final String input;
        private int pos;

        ExpressionParser(String input) {
            this.input = input.replace(" ", "");
            this.pos = 0;
        }

        double parse() {
            double value = parseExpression();
            if (pos != input.length()) {
                throw new IllegalArgumentException("表达式存在无法识别的字符: " + input.substring(pos));
            }
            return value;
        }

        /** expression = term (('+' | '-') term)* */
        private double parseExpression() {
            double value = parseTerm();
            while (pos < input.length()) {
                char c = input.charAt(pos);
                if (c == '+' || c == '-') {
                    pos++;
                    double rhs = parseTerm();
                    value = (c == '+') ? value + rhs : value - rhs;
                } else {
                    break;
                }
            }
            return value;
        }

        /** term = factor (('*' | '/') factor)* */
        private double parseTerm() {
            double value = parseFactor();
            while (pos < input.length()) {
                char c = input.charAt(pos);
                if (c == '*' || c == '/') {
                    pos++;
                    double rhs = parseFactor();
                    if (c == '/' && rhs == 0) {
                        throw new IllegalArgumentException("除数不能为0");
                    }
                    value = (c == '*') ? value * rhs : value / rhs;
                } else {
                    break;
                }
            }
            return value;
        }

        /** factor = number | '(' expression ')' */
        private double parseFactor() {
            if (pos >= input.length()) {
                throw new IllegalArgumentException("表达式不完整");
            }
            char c = input.charAt(pos);
            if (c == '(') {
                pos++;
                double value = parseExpression();
                if (pos >= input.length() || input.charAt(pos) != ')') {
                    throw new IllegalArgumentException("缺少右括号");
                }
                pos++;
                return value;
            }
            if (c == '-' || c == '+') {
                pos++;
                return (c == '-') ? -parseFactor() : parseFactor();
            }
            int start = pos;
            while (pos < input.length() && (Character.isDigit(input.charAt(pos)) || input.charAt(pos) == '.')) {
                pos++;
            }
            if (start == pos) {
                throw new IllegalArgumentException("位置 " + start + " 不是有效数字");
            }
            return Double.parseDouble(input.substring(start, pos));
        }
    }
}
