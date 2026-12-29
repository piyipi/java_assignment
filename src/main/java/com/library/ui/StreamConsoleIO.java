package com.library.ui;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.Reader;
import java.util.Objects;

/**
 * 基于字符流的 {@link ConsoleIO} 实现。
 *
 * <p>生产环境使用标准输入输出；测试可注入 {@link java.io.StringReader} 与
 * {@link java.io.PrintWriter} 驱动同样的交互代码。</p>
 */
public final class StreamConsoleIO implements ConsoleIO {

    private final BufferedReader reader;
    private final PrintWriter writer;

    /**
     * 创建字符流控制台。
     *
     * @param reader 字符输入流
     * @param writer 输出打印器
     */
    public StreamConsoleIO(Reader reader, PrintWriter writer) {
        this.reader = new BufferedReader(Objects.requireNonNull(reader, "输入流不能为空"));
        this.writer = Objects.requireNonNull(writer, "输出流不能为空");
    }

    /**
     * 创建绑定标准输入输出的控制台实现。
     *
     * @return 标准控制台
     */
    public static StreamConsoleIO standard() {
        return new StreamConsoleIO(new InputStreamReader(System.in), new PrintWriter(System.out, true));
    }

    @Override
    public String readLine(String prompt) {
        if (prompt != null && !prompt.isEmpty()) {
            writer.print(prompt);
            writer.flush();
        }
        try {
            return reader.readLine();
        } catch (IOException e) {
            return null;
        }
    }

    @Override
    public void print(String text) {
        writer.print(text == null ? "" : text);
        writer.flush();
    }

    @Override
    public void println(String text) {
        writer.println(text == null ? "" : text);
        writer.flush();
    }

    @Override
    public void println() {
        writer.println();
        writer.flush();
    }
}
