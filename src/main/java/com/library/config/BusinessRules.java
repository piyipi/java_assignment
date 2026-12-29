package com.library.config;

import com.library.exception.ValidationException;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 不可变的图书馆业务规则配置。
 *
 * @param maxActiveLoans 每位读者最多同时未归还的图书数量（1-100）
 * @param loanPeriodDays 借阅期限，自然日（1-365）
 * @param dailyFineRate  每逾期 1 天罚款金额（不小于 0，最多 2 位小数，统一保留 2 位小数）
 */
public record BusinessRules(int maxActiveLoans, int loanPeriodDays, BigDecimal dailyFineRate) {

    /** 默认最大同时借阅数量。 */
    public static final int DEFAULT_MAX_ACTIVE_LOANS = 5;

    /** 默认借阅期限（天）。 */
    public static final int DEFAULT_LOAN_PERIOD_DAYS = 30;

    /** 默认每日逾期罚款（元）。 */
    public static final BigDecimal DEFAULT_DAILY_FINE_RATE = new BigDecimal("0.50");

    /**
     * 校验并规范化业务规则。
     *
     * @throws ValidationException 任意规则超出合法范围时抛出
     */
    public BusinessRules {
        if (maxActiveLoans < 1 || maxActiveLoans > 100) {
            throw new ValidationException("borrow.max-active 必须在 1 到 100 之间");
        }
        if (loanPeriodDays < 1 || loanPeriodDays > 365) {
            throw new ValidationException("loan.period-days 必须在 1 到 365 之间");
        }
        if (dailyFineRate == null) {
            throw new ValidationException("fine.daily-rate 不能为空");
        }
        if (dailyFineRate.signum() < 0) {
            throw new ValidationException("fine.daily-rate 不能为负数");
        }
        if (dailyFineRate.scale() > 2) {
            throw new ValidationException("fine.daily-rate 最多保留 2 位小数");
        }
        dailyFineRate = dailyFineRate.setScale(2, RoundingMode.UNNECESSARY);
    }

    /**
     * 返回内置默认规则：最多 5 本、借期 30 天、每天 0.50 元。
     *
     * @return 默认业务规则
     */
    public static BusinessRules defaults() {
        return new BusinessRules(DEFAULT_MAX_ACTIVE_LOANS, DEFAULT_LOAN_PERIOD_DAYS, DEFAULT_DAILY_FINE_RATE);
    }
}
