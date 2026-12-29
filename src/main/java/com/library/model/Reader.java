package com.library.model;

import com.library.exception.ValidationException;
import com.library.util.ValidationUtils;

import java.time.LocalDate;

/**
 * 读者实体。
 *
 * <p>封装读者基本信息与逻辑删除规则。读者编号与注册日期创建后不可变，
 * 仅正常状态读者可修改资料；历史借阅记录通过编号继续关联已逻辑删除的读者。</p>
 */
public final class Reader {

    private final String readerId;
    private String name;
    private String phone;
    private String email;
    private ReaderStatus status;
    private final LocalDate registeredDate;

    /**
     * 创建一位新的正常状态读者。
     *
     * @param readerId       读者编号，格式为 R + 6 位数字
     * @param name           姓名
     * @param phone          电话
     * @param email          可选邮箱，空串或 {@code null} 会规范化为 {@code null}
     * @param registeredDate 注册日期
     * @throws ValidationException 任一字段不合法时抛出
     */
    public Reader(String readerId, String name, String phone, String email, LocalDate registeredDate) {
        this.readerId = ValidationUtils.requireId(readerId, "R", "读者编号");
        this.name = ValidationUtils.requireText(name, "姓名", 50);
        this.phone = ValidationUtils.normalizePhone(phone);
        this.email = ValidationUtils.normalizeEmail(email);
        if (registeredDate == null) {
            throw new ValidationException("注册日期不能为空");
        }
        this.registeredDate = registeredDate;
        this.status = ReaderStatus.ACTIVE;
    }

    private Reader(String readerId, String name, String phone, String email,
                   ReaderStatus status, LocalDate registeredDate) {
        this.readerId = ValidationUtils.requireId(readerId, "R", "读者编号");
        this.name = ValidationUtils.requireText(name, "姓名", 50);
        this.phone = ValidationUtils.normalizePhone(phone);
        this.email = ValidationUtils.normalizeEmail(email);
        if (status == null) {
            throw new ValidationException("读者状态不能为空");
        }
        if (registeredDate == null) {
            throw new ValidationException("注册日期不能为空");
        }
        this.status = status;
        this.registeredDate = registeredDate;
    }

    /**
     * 从持久化数据恢复读者对象。
     *
     * @param readerId       读者编号
     * @param name           姓名
     * @param phone          电话
     * @param email          可选邮箱
     * @param status         读者状态
     * @param registeredDate 注册日期
     * @return 恢复的读者对象
     * @throws ValidationException 字段不合法时抛出
     */
    public static Reader restore(String readerId, String name, String phone, String email,
                                 ReaderStatus status, LocalDate registeredDate) {
        return new Reader(readerId, name, phone, email, status, registeredDate);
    }

    /**
     * 修改读者联系方式。
     *
     * @param name  新姓名
     * @param phone 新电话
     * @param email 新邮箱，空值会规范化为 {@code null}
     * @throws ValidationException      字段不合法时抛出
     * @throws IllegalArgumentException 读者已删除时抛出
     */
    public void updateContact(String name, String phone, String email) {
        ensureActive();
        String normalizedName = ValidationUtils.requireText(name, "姓名", 50);
        String normalizedPhone = ValidationUtils.normalizePhone(phone);
        String normalizedEmail = ValidationUtils.normalizeEmail(email);
        this.name = normalizedName;
        this.phone = normalizedPhone;
        this.email = normalizedEmail;
    }

    /**
     * 逻辑删除读者：状态置为 {@code DELETED}。
     *
     * @param activeLoanCount 当前未归还借阅数，必须为 0
     * @throws IllegalArgumentException 读者已删除或仍存在未归还借阅时抛出
     */
    public void markDeleted(int activeLoanCount) {
        ensureActive();
        if (activeLoanCount != 0) {
            throw new IllegalArgumentException("存在未归还借阅时不能删除读者");
        }
        status = ReaderStatus.DELETED;
    }

    /**
     * 判断读者是否处于正常状态。
     *
     * @return 状态为 {@code ACTIVE} 时返回 {@code true}
     */
    public boolean isActive() {
        return status == ReaderStatus.ACTIVE;
    }

    /**
     * 返回当前读者的深拷贝副本。
     *
     * @return 字段完全相同的副本
     */
    public Reader copy() {
        return new Reader(readerId, name, phone, email, status, registeredDate);
    }

    private void ensureActive() {
        if (status != ReaderStatus.ACTIVE) {
            throw new IllegalArgumentException("已删除的读者不能执行该操作");
        }
    }

    public String getReaderId() {
        return readerId;
    }

    public String getName() {
        return name;
    }

    public String getPhone() {
        return phone;
    }

    public String getEmail() {
        return email;
    }

    public ReaderStatus getStatus() {
        return status;
    }

    public LocalDate getRegisteredDate() {
        return registeredDate;
    }
}
