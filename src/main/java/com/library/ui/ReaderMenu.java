package com.library.ui;

import com.library.exception.LibraryException;
import com.library.model.Book;
import com.library.model.BookSearchCriteria;
import com.library.model.BorrowRecord;
import com.library.model.Reader;
import com.library.service.BookService;
import com.library.service.BorrowService;
import com.library.service.ReaderService;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * 读者端控制台菜单：查询图书、借书、还书、查看本人当前借阅与历史记录。
 *
 * <p>读者端仅允许操作与查看本人记录：还书时调用
 * {@link BorrowService#returnBookForReader(String, String)}，由服务层校验记录归属。</p>
 */
final class ReaderMenu {

    private final Reader reader;
    private final BookService bookService;
    private final ReaderService readerService;
    private final BorrowService borrowService;
    private final ConsoleIO io;
    private final InputReader input;
    private final Clock clock;

    ReaderMenu(Reader reader, BookService bookService, ReaderService readerService,
               BorrowService borrowService, ConsoleIO io, InputReader input, Clock clock) {
        this.reader = Objects.requireNonNull(reader);
        this.bookService = Objects.requireNonNull(bookService);
        this.readerService = Objects.requireNonNull(readerService);
        this.borrowService = Objects.requireNonNull(borrowService);
        this.io = Objects.requireNonNull(io);
        this.input = Objects.requireNonNull(input);
        this.clock = Objects.requireNonNull(clock);
    }

    void run() {
        while (true) {
            io.println();
            io.println("---------- 读者端：" + reader.getName() + "（" + reader.getReaderId() + "） ----------");
            io.println("1. 查询/浏览图书");
            io.println("2. 借书");
            io.println("3. 还书");
            io.println("4. 我的当前借阅");
            io.println("5. 我的历史记录");
            io.println("0. 返回主菜单");
            int choice = input.readInt("请选择: ", 0, 5);
            if (choice == 0) {
                return;
            }
            try {
                switch (choice) {
                    case 1 -> searchBooks();
                    case 2 -> borrowBook();
                    case 3 -> returnBook();
                    case 4 -> showCurrentLoans();
                    case 5 -> showHistory();
                    default -> {
                        // 不会到达。
                    }
                }
            } catch (LibraryException e) {
                ViewFormatter.printError(io, e);
            }
        }
    }

    private void searchBooks() {
        String keyword = input.readOptional("关键词（书名/作者/ISBN/分类，直接回车不限制）: ");
        String category = input.readOptional("分类（精确匹配，直接回车不限制）: ");
        boolean availableOnly = input.confirm("只看有可借库存的图书？(y/N): ");
        List<Book> books = bookService.searchBooks(new BookSearchCriteria(keyword, category, availableOnly));
        if (books.isEmpty()) {
            io.println("未找到符合条件的图书。");
            return;
        }
        io.println(ViewFormatter.formatBooks(books));
    }

    private void borrowBook() {
        String bookId = input.readNonBlank("请输入要借阅的图书编号: ");
        BorrowRecord record = borrowService.borrowBook(reader.getReaderId(), bookId);
        io.println("[成功] 借阅成功！记录编号：" + record.getRecordId()
                + "，借出时间：" + ViewFormatter.formatDateTime(record.getBorrowedAt())
                + "，应还日期：" + record.getDueDate());
    }

    private void returnBook() {
        List<BorrowRecord> currentLoans = borrowService.listCurrentLoans(reader.getReaderId());
        if (currentLoans.isEmpty()) {
            io.println("你当前没有未归还的图书，无需还书。");
            return;
        }
        io.println("以下是你的当前借阅：");
        io.println(ViewFormatter.formatRecords(currentLoans, bookService, readerService, LocalDate.now(clock)));
        String recordId = input.readNonBlank("请输入要归还的记录编号（输入 0 取消）: ");
        if ("0".equals(recordId)) {
            io.println("已取消。");
            return;
        }
        BorrowRecord record = borrowService.returnBookForReader(reader.getReaderId(), recordId);
        io.println("[成功] 归还成功！记录编号：" + record.getRecordId()
                + "，归还时间：" + ViewFormatter.formatDateTime(record.getReturnedAt())
                + "，逾期天数：" + record.getOverdueDays()
                + "，罚款：" + record.getFine().toPlainString() + " 元");
    }

    private void showCurrentLoans() {
        List<BorrowRecord> records = borrowService.listCurrentLoans(reader.getReaderId());
        if (records.isEmpty()) {
            io.println("你当前没有未归还的图书。");
            return;
        }
        io.println(ViewFormatter.formatRecords(records, bookService, readerService, LocalDate.now(clock)));
    }

    private void showHistory() {
        List<BorrowRecord> records = borrowService.listReaderHistory(reader.getReaderId());
        if (records.isEmpty()) {
            io.println("你还没有借阅历史记录。");
            return;
        }
        io.println(ViewFormatter.formatRecords(records, bookService, readerService, LocalDate.now(clock)));
    }
}
