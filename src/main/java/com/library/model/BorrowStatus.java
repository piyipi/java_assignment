package com.library.model;

/**
 * 借阅记录的派生状态。
 *
 * <p>该状态不持久化，由 {@code returnedAt}、{@code dueDate} 与查询当天日期实时计算。</p>
 */
public enum BorrowStatus {

    /** 未归还且未超过应还日期。 */
    BORROWED("借阅中"),

    /** 未归还且当天日期晚于应还日期。 */
    OVERDUE("逾期未还"),

    /** 已归还。 */
    RETURNED("已归还");

    private final String displayName;

    BorrowStatus(String displayName) {
        this.displayName = displayName;
    }

    /**
     * 返回用于界面展示的中文名称。
     *
     * @return 中文状态名
     */
    public String getDisplayName() {
        return displayName;
    }
}
