package com.library.repository;

import com.library.exception.DataAccessException;
import com.library.model.BorrowRecord;
import com.library.util.IdGenerator;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 基于 CSV 文件的借阅记录仓储实现。
 *
 * <p>构造时加载并校验行级字段与单条记录内部一致性（时间顺序、逾期天数与归还日期一致、
 * 未归还记录罚款为 0.00 等）。罚款使用十进制字符串解析，避免浮点误差。</p>
 */
public final class CsvBorrowRecordRepository implements BorrowRecordRepository {

    private static final List<String> HEADERS = List.of(
            "record_id", "book_id", "reader_id", "borrowed_at", "due_date",
            "returned_at", "overdue_days", "fine");

    private final Path filePath;
    private final Map<String, BorrowRecord> records = new LinkedHashMap<>();

    /**
     * 创建借阅记录仓储并立即加载数据文件。
     *
     * @param filePath 借阅记录 CSV 文件路径；文件不存在或为空时视为空数据
     * @throws DataAccessException 文件损坏、格式错误或无法读取时抛出
     */
    public CsvBorrowRecordRepository(Path filePath) {
        if (filePath == null) {
            throw new DataAccessException("借阅记录数据文件路径不能为空");
        }
        this.filePath = filePath.toAbsolutePath().normalize();
        load();
    }

    private void load() {
        List<CsvUtils.CsvRow> rows = CsvUtils.readTable(filePath, HEADERS);
        for (CsvUtils.CsvRow row : rows) {
            try {
                List<String> fields = row.fields();
                if (fields.size() != HEADERS.size()) {
                    throw new IllegalArgumentException("列数错误：期望 " + HEADERS.size() + " 列，实际 " + fields.size() + " 列");
                }
                String recordId = fields.get(0);
                if (records.containsKey(recordId)) {
                    throw new IllegalArgumentException("存在重复借阅记录编号：" + recordId);
                }
                LocalDateTime borrowedAt = LocalDateTime.parse(fields.get(3).trim(), CsvUtils.DATE_TIME_FORMATTER);
                LocalDate dueDate = LocalDate.parse(fields.get(4).trim(), CsvUtils.DATE_FORMATTER);
                String returnedText = fields.get(5).trim();
                LocalDateTime returnedAt = returnedText.isEmpty()
                        ? null
                        : LocalDateTime.parse(returnedText, CsvUtils.DATE_TIME_FORMATTER);
                int overdueDays = Integer.parseInt(fields.get(6).trim());
                BigDecimal fine = new BigDecimal(fields.get(7).trim());
                BorrowRecord record = BorrowRecord.restore(
                        recordId,
                        fields.get(1),
                        fields.get(2),
                        borrowedAt,
                        dueDate,
                        returnedAt,
                        overdueDays,
                        fine);
                records.put(recordId, record);
            } catch (RuntimeException e) {
                throw new DataAccessException("数据文件 " + filePath + " 第 " + row.lineNumber()
                        + " 行解析失败：" + e.getMessage(), e);
            }
        }
    }

    @Override
    public List<BorrowRecord> findAll() {
        List<BorrowRecord> result = new ArrayList<>();
        for (BorrowRecord record : records.values()) {
            result.add(record.copy());
        }
        result.sort(Comparator.comparing(BorrowRecord::getRecordId));
        return result;
    }

    @Override
    public Optional<BorrowRecord> findById(String recordId) {
        if (recordId == null) {
            return Optional.empty();
        }
        BorrowRecord record = records.get(recordId);
        return record == null ? Optional.empty() : Optional.of(record.copy());
    }

    @Override
    public String nextId() {
        return IdGenerator.nextId("BR", records.keySet(), "借阅记录");
    }

    @Override
    public void put(BorrowRecord record) {
        if (record == null) {
            throw new IllegalArgumentException("借阅记录不能为空");
        }
        records.put(record.getRecordId(), record.copy());
    }

    @Override
    public List<BorrowRecord> snapshot() {
        return findAll();
    }

    @Override
    public void restore(List<BorrowRecord> snapshot) {
        if (snapshot == null) {
            throw new IllegalArgumentException("借阅记录快照不能为空");
        }
        records.clear();
        for (BorrowRecord record : snapshot) {
            records.put(record.getRecordId(), record.copy());
        }
    }

    @Override
    public CsvFilePayload prepareWrite() {
        List<BorrowRecord> sorted = findAll();
        List<List<String>> rows = new ArrayList<>();
        for (BorrowRecord record : sorted) {
            rows.add(List.of(
                    record.getRecordId(),
                    record.getBookId(),
                    record.getReaderId(),
                    record.getBorrowedAt().format(CsvUtils.DATE_TIME_FORMATTER),
                    record.getDueDate().format(CsvUtils.DATE_FORMATTER),
                    record.getReturnedAt() == null ? "" : record.getReturnedAt().format(CsvUtils.DATE_TIME_FORMATTER),
                    Integer.toString(record.getOverdueDays()),
                    record.getFine().setScale(2).toPlainString()));
        }
        return new CsvFilePayload(filePath, CsvUtils.render(HEADERS, rows));
    }
}
