package com.library.ui;

import java.util.Objects;

/**
 * 控制台行输入的统一解析与重试封装。
 *
 * <p>所有方法都在内部调用 {@link ConsoleIO#readLine(String)} 并按行解析，避免
 * {@code Scanner.nextInt()} 遗留换行的典型问题。遇到输入结束（EOF）时抛出内部
 * {@link EndOfInputException}，由 {@link ConsoleApp} 统一捕获并正常退出。</p>
 */
final class InputReader {

    private final ConsoleIO io;

    InputReader(ConsoleIO io) {
        this.io = Objects.requireNonNull(io, "控制台 IO 不能为空");
    }

    /**
     * 输入结束（EOF）的内部信号，不属于业务异常，沿菜单调用栈向上传播到 ConsoleApp。
     */
    static final class EndOfInputException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        EndOfInputException() {
            super("输入已结束");
        }
    }

    /**
     * 读取一行并去除首尾空格；输入结束时抛出内部结束信号。
     */
    String readLine(String prompt) {
        String line = io.readLine(prompt);
        if (line == null) {
            throw new EndOfInputException();
        }
        return line.trim();
    }

    /**
     * 读取必填非空文本，空输入时提示并重新读取。
     */
    String readNonBlank(String prompt) {
        while (true) {
            String value = readLine(prompt);
            if (!value.isEmpty()) {
                return value;
            }
            io.println("输入不能为空，请重新输入。");
        }
    }

    /**
     * 读取可为空的文本（返回去除首尾空格后的结果，可能为空串）。
     */
    String readOptional(String prompt) {
        return readLine(prompt);
    }

    /**
     * 读取闭区间内的整数，非法输入时提示并重新读取。
     */
    int readInt(String prompt, int min, int max) {
        while (true) {
            String value = readLine(prompt);
            Integer parsed = tryParseInt(value);
            if (parsed != null && parsed >= min && parsed <= max) {
                return parsed;
            }
            io.println("输入无效，请输入 " + min + " 到 " + max + " 之间的整数。");
        }
    }

    /**
     * 读取可选整数：空输入返回 {@code null}，非法输入提示后重试。
     */
    Integer readOptionalInt(String prompt, int min, int max) {
        while (true) {
            String value = readLine(prompt);
            if (value.isEmpty()) {
                return null;
            }
            Integer parsed = tryParseInt(value);
            if (parsed != null && parsed >= min && parsed <= max) {
                return parsed;
            }
            io.println("输入无效，请输入 " + min + " 到 " + max + " 之间的整数，或直接回车保持不变。");
        }
    }

    /**
     * 读取确认：仅 {@code y} 或 {@code Y} 视为确认，其余输入（包括直接回车）均视为取消。
     */
    boolean confirm(String prompt) {
        return "y".equalsIgnoreCase(readLine(prompt));
    }

    private static Integer tryParseInt(String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
