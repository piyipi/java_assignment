package com.library.model;

/**
 * 读者关键词查询条件。
 *
 * @param keyword 关键词，对读者编号、姓名、电话做忽略大小写的子串匹配；空串表示不过滤
 */
public record ReaderSearchCriteria(String keyword) {

    /**
     * 规范化查询条件，{@code null} 按空串处理并去除首尾空格。
     */
    public ReaderSearchCriteria {
        keyword = keyword == null ? "" : keyword.trim();
    }

    /**
     * 返回无过滤条件的查询对象。
     *
     * @return 空查询条件
     */
    public static ReaderSearchCriteria empty() {
        return new ReaderSearchCriteria("");
    }
}
