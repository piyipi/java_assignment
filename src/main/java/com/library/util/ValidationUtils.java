package com.library.util;

import com.library.exception.ValidationException;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 领域字段的统一校验与规范化工具。
 *
 * <p>所有对外部输入的基础校验集中在这里，保证 UI、服务和模型使用同一套规则。
 * 校验失败统一抛出 {@link ValidationException}，消息可直接展示给用户。</p>
 */
public final class ValidationUtils {

    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final Pattern ISBN_10_PATTERN = Pattern.compile("^\\d{9}[\\dX]$");
    private static final Pattern ISBN_13_PATTERN = Pattern.compile("^\\d{13}$");
    private static final Pattern PHONE_CHARS_PATTERN = Pattern.compile("^[0-9+\\- ]+$");

    private ValidationUtils() {
    }

    /**
     * 校验并返回去除首尾空格后的必填单行文本。
     *
     * @param raw       原始输入
     * @param fieldName 字段中文名，用于错误消息
     * @param maxLength 最大字符数
     * @return 规范化后的文本
     * @throws ValidationException 输入为空、超长或包含换行符时抛出
     */
    public static String requireText(String raw, String fieldName, int maxLength) {
        if (raw == null) {
            throw new ValidationException(fieldName + "不能为空");
        }
        String value = raw.trim();
        if (value.isEmpty()) {
            throw new ValidationException(fieldName + "不能为空");
        }
        if (value.length() > maxLength) {
            throw new ValidationException(fieldName + "长度不能超过 " + maxLength + " 个字符");
        }
        if (value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
            throw new ValidationException(fieldName + "不能包含换行符");
        }
        return value;
    }

    /**
     * 规范化可选 ISBN：空值返回 {@code null}，否则去掉连字符和空格并转大写。
     *
     * <p>非空 ISBN 必须为 10 位（末位可为 X）或 13 位数字。</p>
     *
     * @param raw 原始输入
     * @return 规范化后的 ISBN，或 {@code null}
     * @throws ValidationException 格式不合法时抛出
     */
    public static String normalizeIsbn(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        String compact = raw.trim().replace("-", "").replace(" ", "").toUpperCase(Locale.ROOT);
        boolean valid = ISBN_10_PATTERN.matcher(compact).matches()
                || ISBN_13_PATTERN.matcher(compact).matches();
        if (!valid) {
            throw new ValidationException("ISBN 格式不正确：应为 10 位（末位可为 X）或 13 位数字");
        }
        return compact;
    }

    /**
     * 校验并返回去除首尾空格后的电话号码。
     *
     * <p>长度 5-20，仅允许数字、空格、加号和连字符，且至少包含 5 位数字。</p>
     *
     * @param raw 原始输入
     * @return 规范化后的电话号码
     * @throws ValidationException 格式不合法时抛出
     */
    public static String normalizePhone(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            throw new ValidationException("电话不能为空");
        }
        String value = raw.trim();
        if (value.length() < 5 || value.length() > 20 || !PHONE_CHARS_PATTERN.matcher(value).matches()) {
            throw new ValidationException("电话格式不正确：长度需为 5-20，仅允许数字、空格、+ 和 -");
        }
        long digitCount = value.chars().filter(Character::isDigit).count();
        if (digitCount < 5) {
            throw new ValidationException("电话格式不正确：至少需要包含 5 位数字");
        }
        return value;
    }

    /**
     * 规范化可选邮箱：空值返回 {@code null}，否则校验长度和基本格式。
     *
     * @param raw 原始输入
     * @return 规范化后的邮箱，或 {@code null}
     * @throws ValidationException 格式不合法时抛出
     */
    public static String normalizeEmail(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        String value = raw.trim();
        if (value.length() > 100) {
            throw new ValidationException("邮箱长度不能超过 100 个字符");
        }
        if (!EMAIL_PATTERN.matcher(value).matches()) {
            throw new ValidationException("邮箱格式不正确，请输入类似 name@example.com 的地址");
        }
        return value;
    }

    /**
     * 校验整数是否位于闭区间 [{@code min}, {@code max}]。
     *
     * @param value     待校验整数
     * @param fieldName 字段中文名
     * @param min       最小值（含）
     * @param max       最大值（含）
     * @throws ValidationException 超出范围时抛出
     */
    public static void requireIntInRange(int value, String fieldName, int min, int max) {
        if (value < min || value > max) {
            throw new ValidationException(fieldName + "必须在 " + min + " 到 " + max + " 之间");
        }
    }

    /**
     * 校验业务编号格式：前缀加 6 位数字。
     *
     * @param id        待校验编号
     * @param prefix    预期前缀，例如 {@code B}、{@code R}、{@code BR}
     * @param fieldName 字段中文名
     * @return 原编号
     * @throws ValidationException 编号为空或格式不符时抛出
     */
    public static String requireId(String id, String prefix, String fieldName) {
        if (id == null || !id.matches(Pattern.quote(prefix) + "\\d{6}")) {
            throw new ValidationException(fieldName + "格式不正确：应以 " + prefix + " 开头后接 6 位数字");
        }
        return id;
    }
}
