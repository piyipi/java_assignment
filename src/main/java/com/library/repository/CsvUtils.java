package com.library.repository;

import com.library.exception.DataAccessException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.List;

/**
 * 纯 JDK 实现的 CSV 读写工具，遵循 RFC 4180 的引号与转义语义。
 *
 * <p>文件统一使用 UTF-8（无 BOM）、LF 换行；字段包含逗号、双引号、CR 或 LF 时用双引号包裹，
 * 内部双引号写成两个双引号。读取端支持带引号字段内的逗号和换行。</p>
 */
public final class CsvUtils {

    /** 业务日期格式：{@code uuuu-MM-dd}，严格校验。 */
    public static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE;

    /** 业务时间格式：{@code uuuu-MM-dd'T'HH:mm:ss}，严格校验且不接受小数秒。 */
    public static final DateTimeFormatter DATE_TIME_FORMATTER =
            DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss").withResolverStyle(ResolverStyle.STRICT);

    private CsvUtils() {
    }

    /**
     * CSV 数据行。
     *
     * @param lineNumber 该记录在文件中的起始物理行号（从 1 开始）
     * @param fields     解析后的字段列表
     */
    public record CsvRow(int lineNumber, List<String> fields) {

        /**
         * 创建不可变的数据行。
         */
        public CsvRow {
            fields = List.copyOf(fields);
        }
    }

    /**
     * 读取 CSV 文件并校验表头。
     *
     * <p>文件不存在或为 0 字节时返回空列表（不要求表头）；只含表头时也返回空列表。
     * 其余情况要求首行表头与 {@code expectedHeader} 完全一致，并拒绝空行、未闭合引号、
     * 引号后非法字符等格式错误。</p>
     *
     * @param file           文件路径
     * @param expectedHeader 期望的完整表头
     * @return 数据行列表（不含表头）
     * @throws DataAccessException 文件不可读、CSV 语法错误或表头不匹配时抛出
     */
    public static List<CsvRow> readTable(Path file, List<String> expectedHeader) {
        if (file == null) {
            throw new DataAccessException("CSV 文件路径不能为空");
        }
        if (!Files.exists(file)) {
            return List.of();
        }
        if (Files.isDirectory(file)) {
            throw new DataAccessException("数据文件路径是目录而不是文件：" + file);
        }
        String content;
        try {
            content = Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new DataAccessException("读取数据文件失败：" + file + "（" + e.getMessage() + "）", e);
        }
        if (content.isEmpty()) {
            return List.of();
        }
        List<CsvRow> allRows = parse(content, file);
        if (allRows.isEmpty()) {
            return List.of();
        }
        CsvRow header = allRows.get(0);
        if (!header.fields().equals(expectedHeader)) {
            throw new DataAccessException("数据文件表头不匹配：" + file + " 第 1 行，期望 "
                    + String.join(",", expectedHeader) + "，实际 " + String.join(",", header.fields()));
        }
        return List.copyOf(allRows.subList(1, allRows.size()));
    }

    /**
     * 将表头与数据行渲染为完整 CSV 文本（含末尾换行）。
     *
     * @param header 表头
     * @param rows   数据行，每行列数必须与表头一致
     * @return CSV 文本
     * @throws IllegalArgumentException 列数与表头不一致时抛出
     */
    public static String render(List<String> header, List<List<String>> rows) {
        if (header == null || header.isEmpty()) {
            throw new IllegalArgumentException("表头不能为空");
        }
        StringBuilder builder = new StringBuilder();
        appendRow(builder, header);
        for (List<String> row : rows) {
            if (row == null || row.size() != header.size()) {
                throw new IllegalArgumentException("数据行列数必须与表头一致");
            }
            appendRow(builder, row);
        }
        return builder.toString();
    }

    /**
     * 按 RFC 4180 规则转义单个字段。
     *
     * @param value 字段值，{@code null} 按空串处理
     * @return 转义后的字段文本
     */
    public static String escape(String value) {
        if (value == null) {
            return "";
        }
        boolean needsQuote = value.indexOf(',') >= 0 || value.indexOf('"') >= 0
                || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0;
        if (!needsQuote) {
            return value;
        }
        return '"' + value.replace("\"", "\"\"") + '"';
    }

    private static void appendRow(StringBuilder builder, List<String> fields) {
        for (int i = 0; i < fields.size(); i++) {
            if (i > 0) {
                builder.append(',');
            }
            builder.append(escape(fields.get(i)));
        }
        builder.append('\n');
    }

    private static List<CsvRow> parse(String content, Path file) {
        List<CsvRow> rows = new ArrayList<>();
        List<String> fields = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean inQuotes = false;
        boolean afterQuote = false;
        boolean recordStarted = false;
        int line = 1;
        int recordStartLine = 1;
        int i = 0;
        int length = content.length();

        while (i < length) {
            char c = content.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < length && content.charAt(i + 1) == '"') {
                        field.append('"');
                        i += 2;
                    } else {
                        inQuotes = false;
                        afterQuote = true;
                        i++;
                    }
                } else if (c == '\r') {
                    if (i + 1 < length && content.charAt(i + 1) == '\n') {
                        field.append('\n');
                        i += 2;
                    } else {
                        field.append('\n');
                        i++;
                    }
                    line++;
                } else if (c == '\n') {
                    field.append('\n');
                    line++;
                    i++;
                } else {
                    field.append(c);
                    i++;
                }
                continue;
            }

            if (afterQuote) {
                if (c == ',') {
                    fields.add(field.toString());
                    field.setLength(0);
                    afterQuote = false;
                    i++;
                    continue;
                }
                if (c != '\r' && c != '\n') {
                    throw syntaxError(file, line, "双引号闭合后只能出现逗号或换行");
                }
            }

            if (c == '"') {
                if (field.length() > 0) {
                    throw syntaxError(file, line, "未加引号的字段中间不能出现双引号");
                }
                inQuotes = true;
                recordStarted = true;
                i++;
            } else if (c == ',') {
                fields.add(field.toString());
                field.setLength(0);
                recordStarted = true;
                i++;
            } else if (c == '\r' || c == '\n') {
                if (!recordStarted && fields.isEmpty() && field.length() == 0 && !afterQuote) {
                    throw syntaxError(file, line, "CSV 中不允许空行");
                }
                if (c == '\r' && i + 1 < length && content.charAt(i + 1) == '\n') {
                    i += 2;
                } else {
                    i++;
                }
                fields.add(field.toString());
                field.setLength(0);
                rows.add(new CsvRow(recordStartLine, fields));
                fields.clear();
                afterQuote = false;
                recordStarted = false;
                line++;
                recordStartLine = line;
            } else {
                field.append(c);
                recordStarted = true;
                i++;
            }
        }

        if (inQuotes) {
            throw syntaxError(file, recordStartLine, "双引号未闭合");
        }
        if (afterQuote || recordStarted || field.length() > 0 || !fields.isEmpty()) {
            fields.add(field.toString());
            rows.add(new CsvRow(recordStartLine, fields));
        }
        return rows;
    }

    private static DataAccessException syntaxError(Path file, int line, String message) {
        return new DataAccessException("CSV 格式错误：" + file + " 第 " + line + " 行：" + message);
    }
}
