package com.library.exception;

/**
 * 字段或用户输入校验失败时抛出的异常。
 *
 * <p>用于空值、长度、格式、取值范围等不依赖当前业务状态的错误。</p>
 */
public class ValidationException extends LibraryException {

    private static final long serialVersionUID = 1L;

    /**
     * 创建校验异常。
     *
     * @param message 面向用户的中文错误说明
     */
    public ValidationException(String message) {
        super(message);
    }

    /**
     * 创建带原始异常原因的校验异常。
     *
     * @param message 面向用户的中文错误说明
     * @param cause   原始异常
     */
    public ValidationException(String message, Throwable cause) {
        super(message, cause);
    }
}
