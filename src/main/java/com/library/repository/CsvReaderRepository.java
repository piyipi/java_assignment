package com.library.repository;

import com.library.exception.DataAccessException;
import com.library.model.Reader;
import com.library.model.ReaderStatus;
import com.library.util.IdGenerator;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 基于 CSV 文件的读者仓储实现。
 *
 * <p>构造时加载并校验行级字段；日期使用严格 ISO 格式 {@code yyyy-MM-dd}。</p>
 */
public final class CsvReaderRepository implements ReaderRepository {

    private static final List<String> HEADERS = List.of(
            "reader_id", "name", "phone", "email", "status", "registered_date");

    private final Path filePath;
    private final Map<String, Reader> readers = new LinkedHashMap<>();

    /**
     * 创建读者仓储并立即加载数据文件。
     *
     * @param filePath 读者 CSV 文件路径；文件不存在或为空时视为空数据
     * @throws DataAccessException 文件损坏、格式错误或无法读取时抛出
     */
    public CsvReaderRepository(Path filePath) {
        if (filePath == null) {
            throw new DataAccessException("读者数据文件路径不能为空");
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
                String readerId = fields.get(0);
                if (readers.containsKey(readerId)) {
                    throw new IllegalArgumentException("存在重复读者编号：" + readerId);
                }
                Reader reader = Reader.restore(
                        readerId,
                        fields.get(1),
                        fields.get(2),
                        emptyToNull(fields.get(3)),
                        ReaderStatus.valueOf(fields.get(4).trim()),
                        LocalDate.parse(fields.get(5).trim(), CsvUtils.DATE_FORMATTER));
                readers.put(readerId, reader);
            } catch (RuntimeException e) {
                throw new DataAccessException("数据文件 " + filePath + " 第 " + row.lineNumber()
                        + " 行解析失败：" + e.getMessage(), e);
            }
        }
    }

    private static String emptyToNull(String value) {
        return value == null || value.isEmpty() ? null : value;
    }

    @Override
    public List<Reader> findAll() {
        List<Reader> result = new ArrayList<>();
        for (Reader reader : readers.values()) {
            result.add(reader.copy());
        }
        result.sort(Comparator.comparing(Reader::getReaderId));
        return result;
    }

    @Override
    public Optional<Reader> findById(String readerId) {
        if (readerId == null) {
            return Optional.empty();
        }
        Reader reader = readers.get(readerId);
        return reader == null ? Optional.empty() : Optional.of(reader.copy());
    }

    @Override
    public String nextId() {
        return IdGenerator.nextId("R", readers.keySet(), "读者");
    }

    @Override
    public void put(Reader reader) {
        if (reader == null) {
            throw new IllegalArgumentException("读者不能为空");
        }
        readers.put(reader.getReaderId(), reader.copy());
    }

    @Override
    public List<Reader> snapshot() {
        return findAll();
    }

    @Override
    public void restore(List<Reader> snapshot) {
        if (snapshot == null) {
            throw new IllegalArgumentException("读者快照不能为空");
        }
        readers.clear();
        for (Reader reader : snapshot) {
            readers.put(reader.getReaderId(), reader.copy());
        }
    }

    @Override
    public CsvFilePayload prepareWrite() {
        List<Reader> sorted = findAll();
        List<List<String>> rows = new ArrayList<>();
        for (Reader reader : sorted) {
            rows.add(List.of(
                    reader.getReaderId(),
                    reader.getName(),
                    reader.getPhone(),
                    reader.getEmail() == null ? "" : reader.getEmail(),
                    reader.getStatus().name(),
                    reader.getRegisteredDate().format(CsvUtils.DATE_FORMATTER)));
        }
        return new CsvFilePayload(filePath, CsvUtils.render(HEADERS, rows));
    }
}
