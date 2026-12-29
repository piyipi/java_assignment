package com.library.exception;

/**
 * 业务状态或规则冲突时抛出的异常。
 *
 * <p>例如对象不存在、库存不足、超过借阅上限、逾期停借、删除受限、重复归还等。
 * 异常消息面向最终用户，应包含关键业务上下文。</p>
 */
public class BusinessException extends LibraryException {

    private static final long serialVersionUID = 1L;

    /**
     * 创建业务异常。
     *
     * @param message 面向用户的中文错误说明
     */
    public BusinessException(String message) {
        super(message);
    }

    /**
     * 创建带原始异常原因的业务异常。
     *
     * @param message 面向用户的中文错误说明
     * @param cause   原始异常
     */
    public BusinessException(String message, Throwable cause) {
        super(message, cause);
    }
}
