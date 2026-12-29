package com.library.util;

import com.library.exception.BusinessException;

import java.util.Collection;
import java.util.Locale;

/**
 * 业务编号生成工具。
 *
 * <p>编号采用“前缀 + 6 位数字”，如 {@code B000001}。生成规则为同类型全部记录
 * （包括已逻辑删除的记录）最大数字后缀加一，因此删除后的编号永不复用。</p>
 */
public final class IdGenerator {

    private static final int MAX_SEQUENCE = 999_999;

    private IdGenerator() {
    }

    /**
     * 生成下一个编号。
     *
     * @param prefix      编号前缀
     * @param existingIds 当前同类型全部编号（包含已删除对象）
     * @param entityName  实体中文名，用于错误消息
     * @return 新的编号
     * @throws BusinessException 编号已超过 6 位上限时抛出
     */
    public static String nextId(String prefix, Collection<String> existingIds, String entityName) {
        int max = 0;
        for (String id : existingIds) {
            String digits = id.substring(prefix.length());
            max = Math.max(max, Integer.parseInt(digits));
        }
        if (max >= MAX_SEQUENCE) {
            throw new BusinessException(entityName + "编号已达到上限 999999，无法继续新增");
        }
        return String.format(Locale.ROOT, "%s%06d", prefix, max + 1);
    }
}
