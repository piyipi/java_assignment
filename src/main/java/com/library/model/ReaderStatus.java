package com.library.model;

/**
 * 读者状态。
 */
public enum ReaderStatus {

    /** 正常，可查询、修改、借阅。 */
    ACTIVE("正常"),

    /** 已逻辑删除，保留历史引用但不可再操作。 */
    DELETED("已删除");

    private final String displayName;

    ReaderStatus(String displayName) {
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
