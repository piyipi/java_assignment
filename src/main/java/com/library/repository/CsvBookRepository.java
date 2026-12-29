package com.library.repository;

import com.library.exception.DataAccessException;
import com.library.model.Book;
import com.library.model.BookStatus;
import com.library.util.IdGenerator;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 基于 CSV 文件的图书仓储实现。
 *
 * <p>构造时加载并校验单表行级数据；跨表不变量由
 * {@code LibraryIntegrityValidator} 在全部仓储创建后统一检查。</p>
 */
public final class CsvBookRepository implements BookRepository {

    private static final List<String> HEADERS = List.of(
            "book_id", "isbn", "title", "author", "category", "total_copies", "available_copies", "status");

    private final Path filePath;
    private final Map<String, Book> books = new LinkedHashMap<>();

    /**
     * 创建图书仓储并立即加载数据文件。
     *
     * @param filePath 图书 CSV 文件路径；文件不存在或为空时视为空数据
     * @throws DataAccessException 文件损坏、格式错误或无法读取时抛出
     */
    public CsvBookRepository(Path filePath) {
        if (filePath == null) {
            throw new DataAccessException("图书数据文件路径不能为空");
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
                String bookId = fields.get(0);
                if (books.containsKey(bookId)) {
                    throw new IllegalArgumentException("存在重复图书编号：" + bookId);
                }
                Book book = Book.restore(
                        bookId,
                        emptyToNull(fields.get(1)),
                        fields.get(2),
                        fields.get(3),
                        fields.get(4),
                        Integer.parseInt(fields.get(5).trim()),
                        Integer.parseInt(fields.get(6).trim()),
                        BookStatus.valueOf(fields.get(7).trim()));
                books.put(bookId, book);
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
    public List<Book> findAll() {
        List<Book> result = new ArrayList<>();
        for (Book book : books.values()) {
            result.add(book.copy());
        }
        result.sort(Comparator.comparing(Book::getBookId));
        return result;
    }

    @Override
    public Optional<Book> findById(String bookId) {
        if (bookId == null) {
            return Optional.empty();
        }
        Book book = books.get(bookId);
        return book == null ? Optional.empty() : Optional.of(book.copy());
    }

    @Override
    public String nextId() {
        return IdGenerator.nextId("B", books.keySet(), "图书");
    }

    @Override
    public void put(Book book) {
        if (book == null) {
            throw new IllegalArgumentException("图书不能为空");
        }
        books.put(book.getBookId(), book.copy());
    }

    @Override
    public List<Book> snapshot() {
        return findAll();
    }

    @Override
    public void restore(List<Book> snapshot) {
        if (snapshot == null) {
            throw new IllegalArgumentException("图书快照不能为空");
        }
        books.clear();
        for (Book book : snapshot) {
            books.put(book.getBookId(), book.copy());
        }
    }

    @Override
    public CsvFilePayload prepareWrite() {
        List<Book> sorted = findAll();
        List<List<String>> rows = new ArrayList<>();
        for (Book book : sorted) {
            rows.add(List.of(
                    book.getBookId(),
                    book.getIsbn() == null ? "" : book.getIsbn(),
                    book.getTitle(),
                    book.getAuthor(),
                    book.getCategory(),
                    Integer.toString(book.getTotalCopies()),
                    Integer.toString(book.getAvailableCopies()),
                    book.getStatus().name()));
        }
        return new CsvFilePayload(filePath, CsvUtils.render(HEADERS, rows));
    }
}
