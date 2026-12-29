package com.library.exception;

/**
 * 图书馆系统所有受控异常的基类。
 *
 * <p>该异常体系继承自 {@link RuntimeException}，避免在每一层方法签名中重复声明，
 * 但要求业务层只在真正能够处理异常的位置捕获，禁止静默吞掉异常。</p>
 */
public class LibraryException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * 创建受控异常。
     *
     * @param message 面向用户或开发者的中文错误说明
     */
    public LibraryException(String message) {
        super(message);
    }

    /**
     * 创建带原始异常原因的受控异常。
     *
     * @param message 面向用户或开发者的中文错误说明
     * @param cause   原始异常
     */
    public LibraryException(String message, Throwable cause) {
        super(message, cause);
    }
}
