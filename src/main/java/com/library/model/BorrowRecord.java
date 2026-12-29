package com.library.model;

import com.library.exception.ValidationException;
import com.library.util.ValidationUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/**
 * 借阅记录实体。
 *
 * <p>记录创建后只允许从未归还变为已归还一次。记录不保存状态字段：
 * 借阅中、逾期未还与已归还均由 {@link #statusOn(LocalDate)} 根据归还时间、应还日期和当天日期派生。
 * 逾期天数与罚款在归还时计算并固化，之后修改配置不会重算历史记录。</p>
 */
public final class BorrowRecord {

    private static final BigDecimal ZERO_FINE = new BigDecimal("0.00");

    private final String recordId;
    private final String bookId;
    private final String readerId;
    private final LocalDateTime borrowedAt;
    private final LocalDate dueDate;
    private LocalDateTime returnedAt;
    private int overdueDays;
    private BigDecimal fine;

    /**
     * 创建一条新的未归还借阅记录。
     *
     * @param recordId   借阅记录编号，格式为 BR + 6 位数字
     * @param bookId     图书编号
     * @param readerId   读者编号
     * @param borrowedAt 借出时间（精确到秒，纳秒部分会被丢弃）
     * @param dueDate    应还日期，不得早于借出日期
     * @throws ValidationException 参数不合法时抛出
     */
    public BorrowRecord(String recordId, String bookId, String readerId,
                        LocalDateTime borrowedAt, LocalDate dueDate) {
        this(recordId, bookId, readerId, borrowedAt, dueDate, null, 0, ZERO_FINE);
    }

    private BorrowRecord(String recordId, String bookId, String readerId,
                         LocalDateTime borrowedAt, LocalDate dueDate,
                         LocalDateTime returnedAt, int overdueDays, BigDecimal fine) {
        this.recordId = ValidationUtils.requireId(recordId, "BR", "借阅记录编号");
        this.bookId = ValidationUtils.requireId(bookId, "B", "图书编号");
        this.readerId = ValidationUtils.requireId(readerId, "R", "读者编号");
        if (borrowedAt == null) {
            throw new ValidationException("借出时间不能为空");
        }
        this.borrowedAt = borrowedAt.withNano(0);
        if (dueDate == null) {
            throw new ValidationException("应还日期不能为空");
        }
        if (dueDate.isBefore(this.borrowedAt.toLocalDate())) {
            throw new ValidationException("应还日期不能早于借出日期");
        }
        this.dueDate = dueDate;
        if (fine == null) {
            throw new ValidationException("罚款金额不能为空");
        }
        if (fine.signum() < 0) {
            throw new ValidationException("罚款金额不能为负数");
        }
        if (fine.scale() > 2) {
            throw new ValidationException("罚款金额最多保留 2 位小数");
        }
        if (returnedAt == null) {
            if (overdueDays != 0) {
                throw new ValidationException("未归还记录的逾期天数必须为 0");
            }
            if (fine.compareTo(BigDecimal.ZERO) != 0) {
                throw new ValidationException("未归还记录的罚款金额必须为 0.00");
            }
            this.returnedAt = null;
            this.overdueDays = 0;
            this.fine = ZERO_FINE;
        } else {
            LocalDateTime canonicalReturnedAt = returnedAt.withNano(0);
            if (canonicalReturnedAt.isBefore(this.borrowedAt)) {
                throw new ValidationException("归还时间不能早于借出时间");
            }
            int expectedOverdueDays = calculateOverdueDays(dueDate, canonicalReturnedAt);
            if (overdueDays != expectedOverdueDays) {
                throw new ValidationException("逾期天数与应还日期、归还日期不一致");
            }
            this.returnedAt = canonicalReturnedAt;
            this.overdueDays = overdueDays;
            this.fine = fine.setScale(2, RoundingMode.UNNECESSARY);
        }
    }

    /**
     * 从持久化数据恢复借阅记录。
     *
     * @param recordId    借阅记录编号
     * @param bookId      图书编号
     * @param readerId    读者编号
     * @param borrowedAt  借出时间
     * @param dueDate     应还日期
     * @param returnedAt  归还时间，未归还时为 {@code null}
     * @param overdueDays 逾期天数
     * @param fine        罚款金额
     * @return 恢复的借阅记录
     * @throws ValidationException 字段组合不一致或格式不合法时抛出
     */
    public static BorrowRecord restore(String recordId, String bookId, String readerId,
                                       LocalDateTime borrowedAt, LocalDate dueDate,
                                       LocalDateTime returnedAt, int overdueDays, BigDecimal fine) {
        return new BorrowRecord(recordId, bookId, readerId, borrowedAt, dueDate, returnedAt, overdueDays, fine);
    }

    /**
     * 归还图书并固化逾期天数与罚款。
     *
     * <p>逾期天数 = max(0, 应还日期到归还日期经过的天数)；罚款 = 每日罚款 × 逾期天数，
     * 保留 2 位小数并采用 {@link RoundingMode#HALF_UP}。到期日当天归还无罚款。</p>
     *
     * @param returnAt      实际归还时间（精确到秒，纳秒部分会被丢弃）
     * @param dailyFineRate 每日罚款金额
     * @throws IllegalArgumentException 记录已归还、时间倒流或每日罚款非法时抛出
     */
    public void markReturned(LocalDateTime returnAt, BigDecimal dailyFineRate) {
        if (returnedAt != null) {
            throw new IllegalArgumentException("该借阅记录已经归还，不能重复归还");
        }
        if (returnAt == null) {
            throw new IllegalArgumentException("归还时间不能为空");
        }
        if (dailyFineRate == null || dailyFineRate.signum() < 0) {
            throw new IllegalArgumentException("每日罚款金额不能为空或负数");
        }
        LocalDateTime effectiveReturnAt = returnAt.withNano(0);
        if (effectiveReturnAt.isBefore(borrowedAt)) {
            throw new IllegalArgumentException("归还时间不能早于借出时间");
        }
        int days = calculateOverdueDays(dueDate, effectiveReturnAt);
        this.returnedAt = effectiveReturnAt;
        this.overdueDays = days;
        this.fine = dailyFineRate.multiply(BigDecimal.valueOf(days)).setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * 判断记录在指定日期是否逾期未还。
     *
     * @param today 当天日期
     * @return 未归还且 {@code today > dueDate} 时返回 {@code true}
     * @throws IllegalArgumentException {@code today} 为 {@code null} 时抛出
     */
    public boolean isOverdue(LocalDate today) {
        requireDate(today);
        return returnedAt == null && today.isAfter(dueDate);
    }

    /**
     * 计算指定日期下的派生状态。
     *
     * @param today 当天日期
     * @return 已归还、逾期未还或借阅中
     * @throws IllegalArgumentException {@code today} 为 {@code null} 时抛出
     */
    public BorrowStatus statusOn(LocalDate today) {
        requireDate(today);
        if (returnedAt != null) {
            return BorrowStatus.RETURNED;
        }
        return today.isAfter(dueDate) ? BorrowStatus.OVERDUE : BorrowStatus.BORROWED;
    }

    /**
     * 返回指定日期下的逾期天数：已归还记录返回固化的逾期天数，未归还记录动态计算。
     *
     * @param today 当天日期
     * @return 逾期天数，未逾期时为 0
     * @throws IllegalArgumentException {@code today} 为 {@code null} 时抛出
     */
    public int overdueDaysOn(LocalDate today) {
        requireDate(today);
        if (returnedAt != null) {
            return overdueDays;
        }
        return today.isAfter(dueDate) ? Math.toIntExact(ChronoUnit.DAYS.between(dueDate, today)) : 0;
    }

    /**
     * 判断记录是否已归还。
     *
     * @return 已归还返回 {@code true}
     */
    public boolean isReturned() {
        return returnedAt != null;
    }

    /**
     * 返回当前借阅记录的深拷贝副本。
     *
     * @return 字段完全相同的副本
     */
    public BorrowRecord copy() {
        return new BorrowRecord(recordId, bookId, readerId, borrowedAt, dueDate, returnedAt, overdueDays, fine);
    }

    private static int calculateOverdueDays(LocalDate dueDate, LocalDateTime returnAt) {
        long days = ChronoUnit.DAYS.between(dueDate, returnAt.toLocalDate());
        return days <= 0 ? 0 : Math.toIntExact(days);
    }

    private static void requireDate(LocalDate today) {
        if (today == null) {
            throw new IllegalArgumentException("查询日期不能为空");
        }
    }

    public String getRecordId() {
        return recordId;
    }

    public String getBookId() {
        return bookId;
    }

    public String getReaderId() {
        return readerId;
    }

    public LocalDateTime getBorrowedAt() {
        return borrowedAt;
    }

    public LocalDate getDueDate() {
        return dueDate;
    }

    public LocalDateTime getReturnedAt() {
        return returnedAt;
    }

    public int getOverdueDays() {
        return overdueDays;
    }

    public BigDecimal getFine() {
        return fine;
    }
}
