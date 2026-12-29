package com.library.model;

/**
 * 图书组合查询条件。
 *
 * @param keyword       关键词，对书名、作者、ISBN、分类做忽略大小写的子串匹配；空串表示不过滤
 * @param category      分类，忽略大小写的精确匹配；空串表示不过滤
 * @param availableOnly 是否只返回可借册数大于 0 的图书
 */
public record BookSearchCriteria(String keyword, String category, boolean availableOnly) {

    /**
     * 规范化查询条件，{@code null} 按空串处理并去除首尾空格。
     */
    public BookSearchCriteria {
        keyword = keyword == null ? "" : keyword.trim();
        category = category == null ? "" : category.trim();
    }

    /**
     * 返回无任何过滤条件的查询对象。
     *
     * @return 空查询条件
     */
    public static BookSearchCriteria empty() {
        return new BookSearchCriteria("", "", false);
    }
}
