package com.example.reactive.support;

/**
 * 轻量日志工具。
 * 打印当前线程名，方便观察响应式代码中的线程切换（这是学习 Reactor 的关键）。
 */
public final class Log {

    private Log() {
    }

    /** 打印章节标题 */
    public static void title(String text) {
        System.out.println();
        System.out.println("========== " + text + " ==========");
    }

    /** 带线程名打印，%s / %d 等占位符由 String.format 处理 */
    public static void info(String format, Object... args) {
        System.out.printf("[%s] %s%n", Thread.currentThread().getName(), String.format(format, args));
    }
}
