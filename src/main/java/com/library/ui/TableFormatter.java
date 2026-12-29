package com.library.ui;

import java.util.ArrayList;
import java.util.List;

/**
 * 简单文本表格格式化工具。
 *
 * <p>按终端显示宽度计算列宽（中文等全角字符按 2 列计），用于图书、读者与借阅记录列表输出。
 * 不修改字段内容，只在右侧补空格对齐。</p>
 */
final class TableFormatter {

    private TableFormatter() {
    }

    /**
     * 生成带表头和分隔线的文本表格，不含末尾换行。
     *
     * @param headers 表头
     * @param rows    数据行；为空时仍输出表头与分隔线
     * @return 表格文本
     */
    static String format(List<String> headers, List<List<String>> rows) {
        int columnCount = headers.size();
        List<String> safeHeaders = new ArrayList<>();
        for (String header : headers) {
            safeHeaders.add(header == null ? "" : header);
        }
        List<List<String>> safeRows = new ArrayList<>();
        for (List<String> row : rows) {
            if (row.size() != columnCount) {
                throw new IllegalArgumentException("表格数据行列数与表头不一致");
            }
            List<String> safeRow = new ArrayList<>();
            for (String cell : row) {
                safeRow.add(cell == null ? "" : cell);
            }
            safeRows.add(safeRow);
        }

        int[] widths = new int[columnCount];
        for (int i = 0; i < columnCount; i++) {
            widths[i] = displayWidth(safeHeaders.get(i));
        }
        for (List<String> row : safeRows) {
            for (int i = 0; i < columnCount; i++) {
                widths[i] = Math.max(widths[i], displayWidth(row.get(i)));
            }
        }

        StringBuilder builder = new StringBuilder();
        builder.append(separator(widths)).append('\n');
        appendRow(builder, safeHeaders, widths);
        builder.append('\n').append(separator(widths));
        for (List<String> row : safeRows) {
            builder.append('\n');
            appendRow(builder, row, widths);
        }
        return builder.toString();
    }

    private static String separator(int[] widths) {
        StringBuilder builder = new StringBuilder("+");
        for (int width : widths) {
            builder.append("-".repeat(width + 2)).append('+');
        }
        return builder.toString();
    }

    private static void appendRow(StringBuilder builder, List<String> cells, int[] widths) {
        builder.append('|');
        for (int i = 0; i < cells.size(); i++) {
            String cell = cells.get(i);
            int padding = Math.max(0, widths[i] - displayWidth(cell));
            builder.append(' ').append(cell).append(" ".repeat(padding)).append(" |");
        }
    }

    /**
     * 计算字符串在等宽终端中的显示宽度：CJK 全角区间按 2，其余按 1，组合字符按 0。
     */
    static int displayWidth(String text) {
        int width = 0;
        for (int i = 0; i < text.length(); ) {
            int codePoint = text.codePointAt(i);
            width += codePointWidth(codePoint);
            i += Character.charCount(codePoint);
        }
        return width;
    }

    private static int codePointWidth(int codePoint) {
        if (codePoint == 0) {
            return 0;
        }
        int type = Character.getType(codePoint);
        if (type == Character.NON_SPACING_MARK || type == Character.ENCLOSING_MARK
                || type == Character.COMBINING_SPACING_MARK) {
            return 0;
        }
        if (codePoint < 32 || (codePoint >= 0x7F && codePoint < 0xA0)) {
            return 0;
        }
        boolean wide = (codePoint >= 0x1100 && codePoint <= 0x115F)
                || (codePoint >= 0x2E80 && codePoint <= 0xA4CF && codePoint != 0x303F)
                || (codePoint >= 0xAC00 && codePoint <= 0xD7A3)
                || (codePoint >= 0xF900 && codePoint <= 0xFAFF)
                || (codePoint >= 0xFE30 && codePoint <= 0xFE4F)
                || (codePoint >= 0xFF00 && codePoint <= 0xFF60)
                || (codePoint >= 0xFFE0 && codePoint <= 0xFFE6)
                || (codePoint >= 0x20000 && codePoint <= 0x3FFFD);
        return wide ? 2 : 1;
    }
}
