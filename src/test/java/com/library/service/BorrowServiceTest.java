package com.library.service;

import com.library.config.BusinessRules;
import com.library.exception.BusinessException;
import com.library.exception.DataAccessException;
import com.library.model.Book;
import com.library.model.BorrowRecord;
import com.library.model.BorrowStatus;
import com.library.model.Reader;
import com.library.repository.CsvFileTransaction;
import com.library.repository.FileCommitCoordinator;
import com.library.support.MutableClock;
import com.library.support.TestFixture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BorrowServiceTest {

    @TempDir
    Path tempDir;

    private TestFixture fx;

    @BeforeEach
    void setUp() {
        fx = TestFixture.create(tempDir);
    }

    private static List<String> recordIds(List<BorrowRecord> records) {
        return records.stream().map(BorrowRecord::getRecordId).toList();
    }

    @Test
    void shouldBorrowSuccessfullyAndPersistBookAndRecord_whenEligible() {
        Book book = fx.bookService.addBook(null, "图书一", "作者", "分类", 2);
        Reader reader = fx.registerReader("张三");

        BorrowRecord record = fx.borrow(reader.getReaderId(), book.getBookId());

        assertEquals("BR000001", record.getRecordId());
        assertEquals(book.getBookId(), record.getBookId());
        assertEquals(reader.getReaderId(), record.getReaderId());
        assertEquals(LocalDateTime.of(2026, 1, 1, 9, 0, 0), record.getBorrowedAt());
        assertEquals(LocalDate.of(2026, 1, 31), record.getDueDate());
        assertNull(record.getReturnedAt());
        assertEquals(0, record.getOverdueDays());
        assertEquals(new BigDecimal("0.00"), record.getFine());
        assertEquals(1, fx.bookService.getActiveBook(book.getBookId()).getAvailableCopies());

        TestFixture reloaded = TestFixture.reload(fx);
        assertEquals(1, reloaded.recordRepository.findAll().size());
        assertEquals("BR000001", reloaded.recordRepository.findAll().get(0).getRecordId());
        assertEquals(1, reloaded.bookRepository.findById(book.getBookId()).orElseThrow().getAvailableCopies());
        assertTrue(Files.exists(fx.recordsFile));
    }

    @Test
    void shouldRejectMissingEmptyOrDeletedReaderAndBook_whenBorrowing() {
        Book activeBook = fx.bookService.addBook(null, "在架书", "作者", "分类", 1);
        Reader activeReader = fx.registerReader("张三");

        BusinessException missingReader = assertThrows(BusinessException.class,
                () -> fx.borrowService.borrowBook("R999999", "B999999"));
        assertTrue(missingReader.getMessage().contains("读者不存在"));
        assertTrue(assertThrows(BusinessException.class,
                () -> fx.borrowService.borrowBook(" ", activeBook.getBookId()))
                .getMessage().contains("读者编号不能为空"));
        assertTrue(assertThrows(BusinessException.class,
                () -> fx.borrowService.borrowBook(activeReader.getReaderId(), "B999999"))
                .getMessage().contains("图书不存在"));
        assertTrue(assertThrows(BusinessException.class,
                () -> fx.borrowService.borrowBook(activeReader.getReaderId(), " "))
                .getMessage().contains("图书编号不能为空"));

        Reader deletedReader = fx.registerReader("已删除读者");
        fx.readerService.deleteReader(deletedReader.getReaderId());
        assertTrue(assertThrows(BusinessException.class,
                () -> fx.borrowService.borrowBook(deletedReader.getReaderId(), activeBook.getBookId()))
                .getMessage().contains("读者已删除"));

        Book deletedBook = fx.bookService.addBook(null, "已删除书", "作者", "分类", 1);
        fx.bookService.deleteBook(deletedBook.getBookId());
        assertTrue(assertThrows(BusinessException.class,
                () -> fx.borrowService.borrowBook(activeReader.getReaderId(), deletedBook.getBookId()))
                .getMessage().contains("图书已删除"));

        assertTrue(fx.recordRepository.findAll().isEmpty());
        assertEquals(1, fx.bookRepository.findById(activeBook.getBookId()).orElseThrow().getAvailableCopies());
    }

    @Test
    void shouldRejectBorrowAndKeepStock_whenNoAvailableCopies() {
        Book book = fx.bookService.addBook(null, "唯一库存", "作者", "分类", 1);
        Reader first = fx.registerReader("张三");
        Reader second = fx.registerReader("李四");
        fx.borrow(first.getReaderId(), book.getBookId());

        BusinessException error = assertThrows(BusinessException.class,
                () -> fx.borrow(second.getReaderId(), book.getBookId()));

        assertTrue(error.getMessage().contains("无可借库存"));
        assertEquals(0, fx.bookService.getActiveBook(book.getBookId()).getAvailableCopies());
        assertEquals(1, fx.recordRepository.findAll().size());
        assertEquals(0, fx.borrowService.listCurrentLoans(second.getReaderId()).size());
    }

    @Test
    void shouldEnforceBorrowLimitBoundaryOfFive_whenUsingDefaultRules() {
        Reader reader = fx.registerReader("张三");
        Book[] books = new Book[6];
        for (int i = 0; i < books.length; i++) {
            books[i] = fx.bookService.addBook(null, "图书" + (i + 1), "作者", "分类", 1);
        }
        for (int i = 0; i < 5; i++) {
            fx.borrow(reader.getReaderId(), books[i].getBookId());
        }

        BusinessException error = assertThrows(BusinessException.class,
                () -> fx.borrow(reader.getReaderId(), books[5].getBookId()));
        assertTrue(error.getMessage().contains("已达到借阅上限 5 本"));
        assertEquals(5, fx.borrowService.listCurrentLoans(reader.getReaderId()).size());
        assertEquals(1, fx.bookService.getActiveBook(books[5].getBookId()).getAvailableCopies());
        assertEquals(0, fx.bookService.getActiveBook(books[0].getBookId()).getAvailableCopies());

        fx.borrowService.returnBook("BR000001");
        BorrowRecord sixth = fx.borrow(reader.getReaderId(), books[5].getBookId());
        assertEquals("BR000006", sixth.getRecordId());
    }

    @Test
    void shouldApplyCustomRules_whenConfiguredBorrowLimitAndLoanPeriod() {
        MutableClock clock = new MutableClock("2026-01-01T09:00:00");
        BusinessRules rules = new BusinessRules(2, 7, new BigDecimal("2.00"));
        TestFixture custom = TestFixture.create(tempDir.resolve("custom-rules"), clock, rules);
        Reader reader = custom.registerReader("张三");
        Book book1 = custom.bookService.addBook(null, "图书1", "作者", "分类", 1);
        Book book2 = custom.bookService.addBook(null, "图书2", "作者", "分类", 1);
        Book book3 = custom.bookService.addBook(null, "图书3", "作者", "分类", 1);

        BorrowRecord first = custom.borrow(reader.getReaderId(), book1.getBookId());
        assertEquals(LocalDate.of(2026, 1, 8), first.getDueDate());
        custom.borrow(reader.getReaderId(), book2.getBookId());
        BusinessException error = assertThrows(BusinessException.class,
                () -> custom.borrow(reader.getReaderId(), book3.getBookId()));
        assertTrue(error.getMessage().contains("上限 2 本"));
    }

    @Test
    void shouldRejectDuplicateActiveBorrowAndAllowReborrow_whenReturned() {
        Book book = fx.bookService.addBook(null, "可重复借阅", "作者", "分类", 2);
        Reader reader = fx.registerReader("张三");
        BorrowRecord first = fx.borrow(reader.getReaderId(), book.getBookId());

        BusinessException duplicate = assertThrows(BusinessException.class,
                () -> fx.borrow(reader.getReaderId(), book.getBookId()));
        assertTrue(duplicate.getMessage().contains("尚未归还"));
        assertEquals(1, fx.bookService.getActiveBook(book.getBookId()).getAvailableCopies());
        assertEquals(1, fx.recordRepository.findAll().size());

        fx.borrowService.returnBook(first.getRecordId());
        BorrowRecord second = fx.borrow(reader.getReaderId(), book.getBookId());
        assertEquals("BR000002", second.getRecordId());
        assertEquals(1, fx.bookService.getActiveBook(book.getBookId()).getAvailableCopies());
        assertEquals(2, fx.recordRepository.findAll().size());
    }

    @Test
    void shouldAllowBorrowOnDueDateButBlock_whenOverdueExists() {
        fx.clock.set("2026-01-01T09:00:00");
        Reader reader = fx.registerReader("张三");
        Book bookA = fx.bookService.addBook(null, "图书A", "作者", "分类", 1);
        Book bookB = fx.bookService.addBook(null, "图书B", "作者", "分类", 1);
        Book bookC = fx.bookService.addBook(null, "图书C", "作者", "分类", 1);
        BorrowRecord loanA = fx.borrow(reader.getReaderId(), bookA.getBookId());

        fx.clock.set("2026-01-31T23:59:59");
        BorrowRecord loanB = fx.borrow(reader.getReaderId(), bookB.getBookId());
        assertEquals(LocalDate.of(2026, 3, 2), loanB.getDueDate());

        fx.clock.set("2026-02-01T00:00:00");
        BusinessException blocked = assertThrows(BusinessException.class,
                () -> fx.borrow(reader.getReaderId(), bookC.getBookId()));
        assertTrue(blocked.getMessage().contains("逾期未还"));
        assertTrue(blocked.getMessage().contains(loanA.getRecordId()));
        assertEquals(1, fx.bookService.getActiveBook(bookC.getBookId()).getAvailableCopies());
        assertEquals(2, fx.borrowService.listCurrentLoans(reader.getReaderId()).size());

        BorrowRecord returnedA = fx.borrowService.returnBook(loanA.getRecordId());
        assertEquals(1, returnedA.getOverdueDays());
        assertEquals(new BigDecimal("0.50"), returnedA.getFine());
        BorrowRecord loanC = fx.borrow(reader.getReaderId(), bookC.getBookId());
        assertEquals("BR000003", loanC.getRecordId());
    }

    @Test
    void shouldChargeNoFine_whenReturnedOnDueDate() {
        Reader reader = fx.registerReader("张三");
        Book book = fx.bookService.addBook(null, "图书", "作者", "分类", 1);
        BorrowRecord loan = fx.borrow(reader.getReaderId(), book.getBookId());
        fx.clock.set("2026-01-31T23:59:59");

        BorrowRecord returned = fx.borrowService.returnBook(loan.getRecordId());

        assertEquals(LocalDateTime.of(2026, 1, 31, 23, 59, 59), returned.getReturnedAt());
        assertEquals(0, returned.getOverdueDays());
        assertEquals(new BigDecimal("0.00"), returned.getFine());
        assertEquals(1, fx.bookService.getActiveBook(book.getBookId()).getAvailableCopies());

        TestFixture reloaded = TestFixture.reload(fx);
        BorrowRecord persisted = reloaded.recordRepository.findById(loan.getRecordId()).orElseThrow();
        assertEquals(0, persisted.getOverdueDays());
        assertEquals(new BigDecimal("0.00"), persisted.getFine());
        assertTrue(persisted.isReturned());
    }

    @Test
    void shouldChargeTwoDaysFineAndTruncateNanos_whenReturnedOverdue() {
        Reader reader = fx.registerReader("张三");
        Book book = fx.bookService.addBook(null, "图书", "作者", "分类", 1);
        BorrowRecord loan = fx.borrow(reader.getReaderId(), book.getBookId());
        fx.clock.set("2026-02-02T10:30:15");

        BorrowRecord returned = fx.borrowService.returnBook(loan.getRecordId());

        assertEquals(LocalDateTime.of(2026, 2, 2, 10, 30, 15), returned.getReturnedAt());
        assertEquals(2, returned.getOverdueDays());
        assertEquals(new BigDecimal("1.00"), returned.getFine());
        assertEquals(1, fx.bookService.getActiveBook(book.getBookId()).getAvailableCopies());

        TestFixture reloaded = TestFixture.reload(fx);
        BorrowRecord persisted = reloaded.recordRepository.findById(loan.getRecordId()).orElseThrow();
        assertEquals(2, persisted.getOverdueDays());
        assertEquals(new BigDecimal("1.00"), persisted.getFine());
    }

    @Test
    void shouldRejectReturn_whenMissingAlreadyReturnedOrOwnedByAnotherReader() {
        Reader owner = fx.registerReader("张三");
        Reader other = fx.registerReader("李四");
        Book book = fx.bookService.addBook(null, "图书", "作者", "分类", 1);
        BorrowRecord loan = fx.borrow(owner.getReaderId(), book.getBookId());

        assertTrue(assertThrows(BusinessException.class, () -> fx.borrowService.returnBook("BR999999"))
                .getMessage().contains("不存在"));
        assertTrue(assertThrows(BusinessException.class, () -> fx.borrowService.returnBook(" "))
                .getMessage().contains("不能为空"));
        assertTrue(assertThrows(BusinessException.class,
                () -> fx.borrowService.returnBookForReader(" ", loan.getRecordId()))
                .getMessage().contains("读者编号不能为空"));

        BusinessException wrongReader = assertThrows(BusinessException.class,
                () -> fx.borrowService.returnBookForReader(other.getReaderId(), loan.getRecordId()));
        assertTrue(wrongReader.getMessage().contains("其他读者"));
        assertTrue(fx.recordRepository.findById(loan.getRecordId()).orElseThrow().isReturned() == false);
        assertEquals(0, fx.bookService.getActiveBook(book.getBookId()).getAvailableCopies());

        BorrowRecord returned = fx.borrowService.returnBookForReader(owner.getReaderId(), loan.getRecordId());
        assertTrue(returned.isReturned());
        BusinessException duplicate = assertThrows(BusinessException.class,
                () -> fx.borrowService.returnBook(loan.getRecordId()));
        assertTrue(duplicate.getMessage().contains("已经归还"));
        assertEquals(1, fx.bookService.getActiveBook(book.getBookId()).getAvailableCopies());
    }

    @Test
    void shouldRejectReturnAndRollback_whenClockEarlierThanBorrowTime() {
        Reader reader = fx.registerReader("张三");
        Book book = fx.bookService.addBook(null, "图书", "作者", "分类", 1);
        BorrowRecord loan = fx.borrow(reader.getReaderId(), book.getBookId());
        fx.clock.set("2025-12-31T08:00:00");

        BusinessException error = assertThrows(BusinessException.class,
                () -> fx.borrowService.returnBook(loan.getRecordId()));

        assertTrue(error.getMessage().contains("早于借出时间"));
        assertTrue(!fx.recordRepository.findById(loan.getRecordId()).orElseThrow().isReturned());
        assertEquals(0, fx.bookService.getActiveBook(book.getBookId()).getAvailableCopies());
    }

    @Test
    void shouldKeepExistingDueDateAndFrozenFine_whenConfigChanges() {
        Path dataDir = tempDir.resolve("config-change");
        MutableClock clock = new MutableClock("2026-01-01T09:00:00");
        BusinessRules oldRules = new BusinessRules(5, 30, new BigDecimal("0.50"));
        BusinessRules newRules = new BusinessRules(2, 10, new BigDecimal("2.00"));
        BusinessRules laterRules = new BusinessRules(5, 5, new BigDecimal("9.99"));

        TestFixture first = TestFixture.create(dataDir, clock, oldRules);
        Reader reader = first.registerReader("张三");
        Book oldBook = first.bookService.addBook(null, "旧书", "作者", "分类", 1);
        BorrowRecord oldLoan = first.borrow(reader.getReaderId(), oldBook.getBookId());
        assertEquals(LocalDate.of(2026, 1, 31), oldLoan.getDueDate());

        clock.set("2026-02-02T10:00:00");
        TestFixture second = new TestFixture(dataDir, clock, newRules, new CsvFileTransaction());
        assertEquals(LocalDate.of(2026, 1, 31),
                second.recordRepository.findById(oldLoan.getRecordId()).orElseThrow().getDueDate());
        BorrowRecord returnedOld = second.borrowService.returnBook(oldLoan.getRecordId());
        assertEquals(2, returnedOld.getOverdueDays());
        assertEquals(new BigDecimal("4.00"), returnedOld.getFine());

        Book newBook = second.bookService.addBook(null, "新书", "作者", "分类", 2);
        BorrowRecord newLoan = second.borrow(reader.getReaderId(), newBook.getBookId());
        assertEquals(LocalDate.of(2026, 1, 31), oldLoan.getDueDate());
        assertEquals(LocalDate.of(2026, 2, 12), newLoan.getDueDate());
        clock.plusDays(11);
        BorrowRecord returnedNew = second.borrowService.returnBook(newLoan.getRecordId());
        assertEquals(1, returnedNew.getOverdueDays());
        assertEquals(new BigDecimal("2.00"), returnedNew.getFine());

        TestFixture third = new TestFixture(dataDir, clock, laterRules, new CsvFileTransaction());
        BorrowRecord persistedOld = third.recordRepository.findById(oldLoan.getRecordId()).orElseThrow();
        BorrowRecord persistedNew = third.recordRepository.findById(newLoan.getRecordId()).orElseThrow();
        assertEquals(new BigDecimal("4.00"), persistedOld.getFine());
        assertEquals(new BigDecimal("2.00"), persistedNew.getFine());
        assertEquals(LocalDate.of(2026, 2, 12), persistedNew.getDueDate());
    }

    @Test
    void shouldFilterRecordsByReaderBookAndDerivedStatus_andUpdateWithClock() {
        fx.clock.set("2026-01-01T09:00:00");
        Reader r1 = fx.registerReader("张三");
        Reader r2 = fx.registerReader("李四");
        Book bookA = fx.bookService.addBook(null, "图书A", "作者", "分类", 1);
        Book bookB = fx.bookService.addBook(null, "图书B", "作者", "分类", 1);
        Book bookC = fx.bookService.addBook(null, "图书C", "作者", "分类", 1);
        BorrowRecord br1 = fx.borrow(r1.getReaderId(), bookA.getBookId());
        BorrowRecord br2 = fx.borrow(r2.getReaderId(), bookB.getBookId());
        fx.clock.set("2026-01-31T12:00:00");
        fx.borrowService.returnBook(br2.getRecordId());
        BorrowRecord br3 = fx.borrow(r2.getReaderId(), bookC.getBookId());
        fx.clock.set("2026-02-05T09:00:00");

        assertEquals(List.of("BR000001", "BR000002", "BR000003"),
                recordIds(fx.borrowService.searchRecords("", "", null)));
        assertEquals(List.of("BR000001"),
                recordIds(fx.borrowService.searchRecords(" R000001 ", null, null)));
        assertEquals(List.of("BR000003"),
                recordIds(fx.borrowService.searchRecords(null, bookC.getBookId(), null)));
        assertEquals(List.of("BR000003"),
                recordIds(fx.borrowService.searchRecords(null, null, BorrowStatus.BORROWED)));
        assertEquals(List.of("BR000001"),
                recordIds(fx.borrowService.searchRecords(null, null, BorrowStatus.OVERDUE)));
        assertEquals(List.of("BR000002"),
                recordIds(fx.borrowService.searchRecords(null, null, BorrowStatus.RETURNED)));
        assertEquals(List.of("BR000003"),
                recordIds(fx.borrowService.searchRecords(r2.getReaderId(), null, BorrowStatus.BORROWED)));
        assertTrue(fx.borrowService.searchRecords(r1.getReaderId(), null, BorrowStatus.RETURNED).isEmpty());

        assertEquals(List.of("BR000001"), recordIds(fx.borrowService.listCurrentLoans(r1.getReaderId())));
        assertEquals(List.of("BR000003"), recordIds(fx.borrowService.listCurrentLoans(r2.getReaderId())));
        assertEquals(List.of("BR000002", "BR000003"),
                recordIds(fx.borrowService.listReaderHistory(r2.getReaderId())));
        assertEquals(List.of("BR000001", "BR000002", "BR000003"),
                recordIds(fx.borrowService.listAllRecords()));

        fx.clock.set("2026-03-03T00:00:00");
        assertEquals(List.of("BR000001", "BR000002", "BR000003"),
                recordIds(fx.borrowService.searchRecords("", "", null)));
        assertTrue(fx.borrowService.searchRecords(null, null, BorrowStatus.BORROWED).isEmpty());
        assertEquals(List.of("BR000001", "BR000003"),
                recordIds(fx.borrowService.searchRecords(null, null, BorrowStatus.OVERDUE)));
    }

    @Test
    void shouldRollbackMemoryAndDisk_whenBorrowOrReturnCommitFails() throws IOException {
        Book book = fx.bookService.addBook(null, "图书", "作者", "分类", 2);
        Reader reader = fx.registerReader("张三");
        String booksBeforeBorrow = Files.readString(fx.booksFile, StandardCharsets.UTF_8);
        String recordsBeforeBorrow = readFileOrMissing(fx.recordsFile);
        FileCommitCoordinator failing = payloads -> {
            throw new DataAccessException("模拟磁盘写入失败");
        };
        BorrowService failingService = new BorrowService(
                fx.bookRepository, fx.readerRepository, fx.recordRepository, fx.rules, fx.clock, failing);

        assertThrows(DataAccessException.class,
                () -> failingService.borrowBook(reader.getReaderId(), book.getBookId()));
        assertTrue(fx.recordRepository.findAll().isEmpty());
        assertEquals(2, fx.bookRepository.findById(book.getBookId()).orElseThrow().getAvailableCopies());
        assertEquals(booksBeforeBorrow, Files.readString(fx.booksFile, StandardCharsets.UTF_8));
        assertEquals(recordsBeforeBorrow, readFileOrMissing(fx.recordsFile));

        BorrowRecord loan = fx.borrow(reader.getReaderId(), book.getBookId());
        String booksBeforeReturn = Files.readString(fx.booksFile, StandardCharsets.UTF_8);
        String recordsBeforeReturn = Files.readString(fx.recordsFile, StandardCharsets.UTF_8);
        assertThrows(DataAccessException.class,
                () -> failingService.returnBook(loan.getRecordId()));
        BorrowRecord inMemory = fx.recordRepository.findById(loan.getRecordId()).orElseThrow();
        assertTrue(!inMemory.isReturned());
        assertEquals(1, fx.bookRepository.findById(book.getBookId()).orElseThrow().getAvailableCopies());
        assertEquals(booksBeforeReturn, Files.readString(fx.booksFile, StandardCharsets.UTF_8));
        assertEquals(recordsBeforeReturn, Files.readString(fx.recordsFile, StandardCharsets.UTF_8));
    }

    private static String readFileOrMissing(Path file) throws IOException {
        return Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8) : "<missing>";
    }
}
