package com.library.support;

import com.library.config.BusinessRules;
import com.library.model.Book;
import com.library.model.BorrowRecord;
import com.library.model.Reader;
import com.library.repository.CsvBookRepository;
import com.library.repository.CsvBorrowRecordRepository;
import com.library.repository.CsvFileTransaction;
import com.library.repository.CsvReaderRepository;
import com.library.repository.FileCommitCoordinator;
import com.library.service.BookService;
import com.library.service.BorrowService;
import com.library.service.ReaderService;

import java.nio.file.Path;

/**
 * 集成测试夹具：基于指定数据目录组装真实的 CSV 仓储、服务与可推进时钟。
 */
public final class TestFixture {

    public final Path dataDir;
    public final Path booksFile;
    public final Path readersFile;
    public final Path recordsFile;
    public final MutableClock clock;
    public final BusinessRules rules;
    public final FileCommitCoordinator coordinator;
    public final CsvBookRepository bookRepository;
    public final CsvReaderRepository readerRepository;
    public final CsvBorrowRecordRepository recordRepository;
    public final BookService bookService;
    public final ReaderService readerService;
    public final BorrowService borrowService;

    public TestFixture(Path dataDir, MutableClock clock, BusinessRules rules, FileCommitCoordinator coordinator) {
        this.dataDir = dataDir;
        this.booksFile = dataDir.resolve("books.csv");
        this.readersFile = dataDir.resolve("readers.csv");
        this.recordsFile = dataDir.resolve("borrow-records.csv");
        this.clock = clock;
        this.rules = rules;
        this.coordinator = coordinator;
        this.bookRepository = new CsvBookRepository(booksFile);
        this.readerRepository = new CsvReaderRepository(readersFile);
        this.recordRepository = new CsvBorrowRecordRepository(recordsFile);
        this.bookService = new BookService(bookRepository, recordRepository, coordinator);
        this.readerService = new ReaderService(readerRepository, recordRepository, coordinator, clock);
        this.borrowService = new BorrowService(
                bookRepository, readerRepository, recordRepository, rules, clock, coordinator);
    }

    public static TestFixture create(Path dataDir) {
        return new TestFixture(dataDir, new MutableClock("2026-01-01T09:00:00"),
                BusinessRules.defaults(), new CsvFileTransaction());
    }

    public static TestFixture create(Path dataDir, MutableClock clock) {
        return new TestFixture(dataDir, clock, BusinessRules.defaults(), new CsvFileTransaction());
    }

    public static TestFixture create(Path dataDir, MutableClock clock, BusinessRules rules) {
        return new TestFixture(dataDir, clock, rules, new CsvFileTransaction());
    }

    public static TestFixture reload(TestFixture original) {
        return new TestFixture(original.dataDir, original.clock, original.rules, new CsvFileTransaction());
    }

    public Book addBook(String title) {
        return bookService.addBook(null, title, "测试作者", "测试分类", 1);
    }

    public Reader registerReader(String name) {
        return readerService.registerReader(name, "13800138000", null);
    }

    public BorrowRecord borrow(String readerId, String bookId) {
        return borrowService.borrowBook(readerId, bookId);
    }
}
