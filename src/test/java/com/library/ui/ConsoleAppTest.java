package com.library.ui;

import com.library.config.BusinessRules;
import com.library.exception.DataAccessException;
import com.library.model.Book;
import com.library.model.BookStatus;
import com.library.model.BorrowRecord;
import com.library.model.Reader;
import com.library.repository.CsvFileTransaction;
import com.library.repository.FileCommitCoordinator;
import com.library.support.MutableClock;
import com.library.support.TestFixture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConsoleAppTest {

    @TempDir
    Path tempDir;

    private record RunResult(int exitCode, String output) {
    }

    private static RunResult run(TestFixture fixture, String script) {
        StringWriter output = new StringWriter();
        ConsoleIO io = new StreamConsoleIO(new StringReader(script), new PrintWriter(output, true));
        ConsoleApp app = new ConsoleApp(
                fixture.bookService, fixture.readerService, fixture.borrowService, io, fixture.clock);
        int exitCode = app.run();
        return new RunResult(exitCode, output.toString().replace("\r\n", "\n"));
    }

    private static String lines(String... lines) {
        return String.join("\n", lines) + "\n";
    }

    @Test
    void shouldExitWithZeroAndFarewell_whenChoosingZero() {
        TestFixture fx = TestFixture.create(tempDir);

        RunResult result = run(fx, "0\n");

        assertEquals(0, result.exitCode());
        assertTrue(result.output().contains("感谢使用，再见。"));
    }

    @Test
    void shouldExitGracefullyWithZero_whenInputEndsAtAnyMenuLevel() {
        TestFixture fx = TestFixture.create(tempDir);

        RunResult atStart = run(fx, "");
        assertEquals(0, atStart.exitCode());
        assertTrue(atStart.output().contains("输入已结束，系统退出。"));

        RunResult atAdmin = run(fx, "1\n");
        assertEquals(0, atAdmin.exitCode());
        assertTrue(atAdmin.output().contains("输入已结束，系统退出。"));

        RunResult atAddBook = run(fx, "1\n1\n1\n");
        assertEquals(0, atAddBook.exitCode());
        assertTrue(atAddBook.output().contains("输入已结束，系统退出。"));
    }

    @Test
    void shouldRepromptWithoutCrashing_whenMenuInputIsNonNumericOrOutOfRange() {
        TestFixture fx = TestFixture.create(tempDir);

        RunResult mainMenu = run(fx, "abc\n99\n2\n0\n0\n");
        assertEquals(0, mainMenu.exitCode());
        assertTrue(mainMenu.output().contains("输入无效，请输入 0 到 2 之间的整数。"));
        assertTrue(mainMenu.output().contains("感谢使用，再见。"));

        RunResult adminMenu = run(fx, "1\n1\nxyz\n9\n0\n0\n0\n");
        assertEquals(0, adminMenu.exitCode());
        assertTrue(adminMenu.output().contains("输入无效，请输入 0 到 5 之间的整数。"));
        assertTrue(adminMenu.output().contains("感谢使用，再见。"));
    }

    @Test
    void shouldRepromptBlankRequiredField_whenAddingBook() {
        TestFixture fx = TestFixture.create(tempDir);
        String script = lines(
                "1", "1", "1",
                "9787111123456",
                "",
                "测试图书", "测试作者", "计算机", "2",
                "0", "0", "0");

        RunResult result = run(fx, script);

        assertEquals(0, result.exitCode());
        assertTrue(result.output().contains("输入不能为空，请重新输入。"));
        assertTrue(result.output().contains("图书已新增，编号：B000001"));
        Book book = fx.bookService.getActiveBook("B000001");
        assertEquals("测试图书", book.getTitle());
        assertEquals("9787111123456", book.getIsbn());
        assertEquals(2, book.getTotalCopies());
    }

    @Test
    void shouldShowServiceErrorAndContinue_whenAddingBookWithInvalidIsbn() {
        TestFixture fx = TestFixture.create(tempDir);
        String script = lines(
                "1", "1", "1",
                "123", "无效ISBN图书", "作者", "计算机", "1",
                "1",
                "", "有效图书", "作者", "计算机", "1",
                "0", "0", "0");

        RunResult result = run(fx, script);

        assertEquals(0, result.exitCode());
        assertTrue(result.output().contains("[错误] ISBN 格式不正确"));
        assertTrue(result.output().contains("图书已新增，编号：B000001"));
        assertEquals(1, fx.bookService.listActiveBooks().size());
        assertEquals("有效图书", fx.bookService.getActiveBook("B000001").getTitle());
    }

    @Test
    void shouldKeepFieldsWhenBlankAndClearIsbnWithDash_whenUpdatingBook() {
        TestFixture fx = TestFixture.create(tempDir);
        fx.bookService.addBook("9787111123456", "旧书名", "旧作者", "计算机", 2);

        RunResult keep = run(fx, lines(
                "1", "1", "4", "B000001",
                "", "", "新作者", "", "",
                "0", "0", "0"));
        assertEquals(0, keep.exitCode());
        assertTrue(keep.output().contains("图书 B000001 已修改"));
        Book afterKeep = fx.bookService.getActiveBook("B000001");
        assertEquals("9787111123456", afterKeep.getIsbn());
        assertEquals("旧书名", afterKeep.getTitle());
        assertEquals("新作者", afterKeep.getAuthor());
        assertEquals("计算机", afterKeep.getCategory());
        assertEquals(2, afterKeep.getTotalCopies());

        RunResult clear = run(fx, lines(
                "1", "1", "4", "B000001",
                "-", "", "", "", "",
                "0", "0", "0"));
        assertEquals(0, clear.exitCode());
        Book afterClear = fx.bookService.getActiveBook("B000001");
        assertNull(afterClear.getIsbn());
        assertEquals("新作者", afterClear.getAuthor());
        assertEquals("旧书名", afterClear.getTitle());
    }

    @Test
    void shouldCancelDeleteByDefaultAndDeleteOnlyAfterConfirmation() {
        TestFixture fx = TestFixture.create(tempDir);
        fx.bookService.addBook(null, "可删除图书", "作者", "分类", 1);

        RunResult cancel = run(fx, lines("1", "1", "5", "B000001", "", "0", "0", "0"));
        assertEquals(0, cancel.exitCode());
        assertTrue(cancel.output().contains("已取消。"));
        assertEquals(BookStatus.ACTIVE, fx.bookService.getActiveBook("B000001").getStatus());

        RunResult confirm = run(fx, lines("1", "1", "5", "B000001", "y", "0", "0", "0"));
        assertEquals(0, confirm.exitCode());
        assertTrue(confirm.output().contains("图书 B000001 已删除"));
        assertEquals(BookStatus.DELETED, fx.bookRepository.findById("B000001").orElseThrow().getStatus());
    }

    @Test
    void shouldRegisterAndUpdateReaderAndClearEmailWithDash() {
        TestFixture fx = TestFixture.create(tempDir);
        String script = lines(
                "1", "2", "1",
                "张三", "13800138000", "zhangsan@example.com",
                "4", "R000001", "", "", "-",
                "0", "0", "0");

        RunResult result = run(fx, script);

        assertEquals(0, result.exitCode());
        assertTrue(result.output().contains("读者已注册，编号：R000001"));
        assertTrue(result.output().contains("读者 R000001 的资料已修改。"));
        Reader reader = fx.readerService.getActiveReader("R000001");
        assertEquals("张三", reader.getName());
        assertEquals("13800138000", reader.getPhone());
        assertNull(reader.getEmail());
    }

    @Test
    void shouldCompleteReaderBrowseBorrowCurrentReturnAndHistoryFlow() {
        TestFixture fx = TestFixture.create(tempDir);
        fx.bookService.addBook("9787111123456", "Java 编程思想", "Bruce Eckel", "计算机", 1);
        fx.registerReader("张三");
        String script = lines(
                "2", "R000001",
                "1", "", "", "n",
                "2", "B000001",
                "4",
                "3", "BR000001",
                "5",
                "0", "0");

        RunResult result = run(fx, script);

        assertEquals(0, result.exitCode());
        assertTrue(result.output().contains("欢迎，张三（R000001）"));
        assertTrue(result.output().contains("Java 编程思想"));
        assertTrue(result.output().contains("借阅成功！记录编号：BR000001"));
        assertTrue(result.output().contains("借阅中"));
        assertTrue(result.output().contains("归还成功！记录编号：BR000001"));
        assertTrue(result.output().contains("逾期天数：0"));
        assertTrue(result.output().contains("罚款：0.00 元"));
        assertTrue(result.output().contains("已归还"));
        BorrowRecord record = fx.recordRepository.findById("BR000001").orElseThrow();
        assertTrue(record.isReturned());
        assertEquals(1, fx.bookService.getActiveBook("B000001").getAvailableCopies());
    }

    @Test
    void shouldDisplayOverdueStatusAndSettleFine_whenReaderReturnsOverdueBook() {
        TestFixture fx = TestFixture.create(tempDir);
        Book book = fx.addBook("图书");
        Reader reader = fx.registerReader("张三");
        fx.borrow(reader.getReaderId(), book.getBookId());
        fx.clock.set("2026-02-02T10:00:00");
        String script = lines(
                "2", "R000001",
                "4",
                "3", "BR000001",
                "5",
                "0", "0");

        RunResult result = run(fx, script);

        assertEquals(0, result.exitCode());
        assertTrue(result.output().contains("逾期未还"));
        assertTrue(result.output().contains("罚款：1.00 元"));
        assertTrue(result.output().contains("已归还"));
        BorrowRecord record = fx.recordRepository.findById("BR000001").orElseThrow();
        assertEquals(2, record.getOverdueDays());
        assertEquals("1.00", record.getFine().toPlainString());
    }

    @Test
    void shouldShowDeletedBookAndReaderNamesInAdminRecordQuery() {
        TestFixture fx = TestFixture.create(tempDir);
        Book book = fx.bookService.addBook(null, "已删除的书", "作者", "分类", 1);
        Reader reader = fx.registerReader("已删除读者");
        BorrowRecord record = fx.borrow(reader.getReaderId(), book.getBookId());
        fx.clock.set("2026-01-31T12:00:00");
        fx.borrowService.returnBook(record.getRecordId());
        fx.bookService.deleteBook(book.getBookId());
        fx.readerService.deleteReader(reader.getReaderId());

        RunResult result = run(fx, lines("1", "3", "3", "", "", "0", "0", "0", "0"));

        assertEquals(0, result.exitCode());
        assertTrue(result.output().contains("已删除的书"));
        assertTrue(result.output().contains("已删除读者"));
        assertTrue(result.output().contains("已归还"));
    }

    @Test
    void shouldRejectUnknownReaderAndReturnToMainMenu_whenEnteringReaderPortal() {
        TestFixture fx = TestFixture.create(tempDir);

        RunResult result = run(fx, lines("2", "R999999", "0"));

        assertEquals(0, result.exitCode());
        assertTrue(result.output().contains("[错误] 读者不存在：R999999"));
        assertTrue(result.output().contains("感谢使用，再见。"));
    }

    @Test
    void shouldReportDataAccessErrorAndKeepMenuAlive_whenSaveFails() {
        AtomicBoolean fail = new AtomicBoolean(false);
        FileCommitCoordinator toggleCoordinator = payloads -> {
            if (fail.get()) {
                throw new DataAccessException("模拟写入失败");
            }
            new CsvFileTransaction().commit(payloads);
        };
        TestFixture fx = new TestFixture(tempDir.resolve("ui-failure"),
                new MutableClock("2026-01-01T09:00:00"), BusinessRules.defaults(), toggleCoordinator);
        fx.addBook("已存在图书");
        fail.set(true);
        String script = lines(
                "1", "1", "1",
                "", "新增失败", "作者", "分类", "1",
                "0", "0", "0");

        RunResult result = run(fx, script);

        assertEquals(0, result.exitCode());
        assertTrue(result.output().contains("[错误] 操作失败，数据未修改：模拟写入失败"));
        assertTrue(result.output().contains("感谢使用，再见。"));
        assertEquals(1, fx.bookRepository.findAll().size());
        assertEquals("已存在图书", fx.bookRepository.findById("B000001").orElseThrow().getTitle());
    }

    @Test
    void shouldNotModifyData_whenCancellingReturnOrChoosingZero() {
        TestFixture fx = TestFixture.create(tempDir);
        Book book = fx.addBook("图书");
        Reader reader = fx.registerReader("张三");
        fx.borrow(reader.getReaderId(), book.getBookId());

        RunResult result = run(fx, lines("2", "R000001", "3", "0", "0", "0"));

        assertEquals(0, result.exitCode());
        assertTrue(result.output().contains("已取消。"));
        assertFalse(fx.recordRepository.findById("BR000001").orElseThrow().isReturned());
        assertEquals(0, fx.bookService.getActiveBook("B000001").getAvailableCopies());
        List<String> titles = fx.bookService.listActiveBooks().stream().map(Book::getTitle).toList();
        assertEquals(List.of("图书"), titles);
    }
}
