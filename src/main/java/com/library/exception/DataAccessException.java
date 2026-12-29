package com.library.exception;

/**
 * 配置文件、数据文件读写或数据一致性校验失败时抛出的异常。
 *
 * <p>该异常表示持久化相关操作失败；服务层在抛出前应保证内存与磁盘状态已回滚到操作前。</p>
 */
public class DataAccessException extends LibraryException {

    private static final long serialVersionUID = 1L;

    /**
     * 创建数据访问异常。
     *
     * @param message 包含文件路径、行号或相关业务编号的中文错误说明
     */
    public DataAccessException(String message) {
        super(message);
    }

    /**
     * 创建带原始异常原因的数据访问异常。
     *
     * @param message 包含文件路径、行号或相关业务编号的中文错误说明
     * @param cause   原始异常
     */
    public DataAccessException(String message, Throwable cause) {
        super(message, cause);
    }
}
