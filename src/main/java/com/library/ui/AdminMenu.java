package com.library.ui;

import com.library.exception.LibraryException;
import com.library.model.Book;
import com.library.model.BookSearchCriteria;
import com.library.model.BorrowRecord;
import com.library.model.BorrowStatus;
import com.library.model.Reader;
import com.library.model.ReaderSearchCriteria;
import com.library.service.BookService;
import com.library.service.BorrowService;
import com.library.service.ReaderService;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * 管理员端控制台菜单：图书管理、读者管理与借阅管理。
 *
 * <p>菜单只负责收集输入、调用服务与展示结果；所有业务规则和持久化回滚由服务层完成。
 * 预期业务异常在当前子菜单循环内转换为中文提示，不中断后续操作。</p>
 */
final class AdminMenu {

    private final BookService bookService;
    private final ReaderService readerService;
    private final BorrowService borrowService;
    private final ConsoleIO io;
    private final InputReader input;
    private final Clock clock;

    AdminMenu(BookService bookService, ReaderService readerService, BorrowService borrowService,
              ConsoleIO io, InputReader input, Clock clock) {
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
            io.println("---------- 管理员端 ----------");
            io.println("1. 图书管理");
            io.println("2. 读者管理");
            io.println("3. 借阅管理");
            io.println("0. 返回主菜单");
            int choice = input.readInt("请选择: ", 0, 3);
            switch (choice) {
                case 1 -> runBookMenu();
                case 2 -> runReaderMenu();
                case 3 -> runBorrowMenu();
                case 0 -> {
                    return;
                }
                default -> {
                    // readInt 已保证范围，此处仅为枚举完备。
                }
            }
        }
    }

    private void runBookMenu() {
        while (true) {
            io.println();
            io.println("---------- 图书管理 ----------");
            io.println("1. 新增图书");
            io.println("2. 图书列表");
            io.println("3. 查询图书");
            io.println("4. 修改图书");
            io.println("5. 删除图书");
            io.println("0. 返回");
            int choice = input.readInt("请选择: ", 0, 5);
            if (choice == 0) {
                return;
            }
            try {
                switch (choice) {
                    case 1 -> addBook();
                    case 2 -> listBooks();
                    case 3 -> searchBooks();
                    case 4 -> updateBook();
                    case 5 -> deleteBook();
                    default -> {
                        // 不会到达。
                    }
                }
            } catch (LibraryException e) {
                ViewFormatter.printError(io, e);
            }
        }
    }

    private void runReaderMenu() {
        while (true) {
            io.println();
            io.println("---------- 读者管理 ----------");
            io.println("1. 注册读者");
            io.println("2. 读者列表");
            io.println("3. 查询读者");
            io.println("4. 修改读者");
            io.println("5. 删除读者");
            io.println("0. 返回");
            int choice = input.readInt("请选择: ", 0, 5);
            if (choice == 0) {
                return;
            }
            try {
                switch (choice) {
                    case 1 -> registerReader();
                    case 2 -> listReaders();
                    case 3 -> searchReaders();
                    case 4 -> updateReader();
                    case 5 -> deleteReader();
                    default -> {
                        // 不会到达。
                    }
                }
            } catch (LibraryException e) {
                ViewFormatter.printError(io, e);
            }
        }
    }

    private void runBorrowMenu() {
        while (true) {
            io.println();
            io.println("---------- 借阅管理 ----------");
            io.println("1. 办理借书");
            io.println("2. 办理还书");
            io.println("3. 借阅记录查询");
            io.println("0. 返回");
            int choice = input.readInt("请选择: ", 0, 3);
            if (choice == 0) {
                return;
            }
            try {
                switch (choice) {
                    case 1 -> borrowBook();
                    case 2 -> returnBook();
                    case 3 -> searchRecords();
                    default -> {
                        // 不会到达。
                    }
                }
            } catch (LibraryException e) {
                ViewFormatter.printError(io, e);
            }
        }
    }

    private void addBook() {
        String isbn = input.readOptional("ISBN（可选，直接回车跳过）: ");
        String title = input.readNonBlank("书名: ");
        String author = input.readNonBlank("作者: ");
        String category = input.readNonBlank("分类: ");
        int totalCopies = input.readInt("馆藏总册数（1-9999）: ", 1, 9999);
        Book book = bookService.addBook(emptyToNull(isbn), title, author, category, totalCopies);
        io.println("[成功] 图书已新增，编号：" + book.getBookId());
    }

    private void listBooks() {
        List<Book> books = bookService.listActiveBooks();
        if (books.isEmpty()) {
            io.println("暂无图书数据。");
            return;
        }
        io.println(ViewFormatter.formatBooks(books));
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

    private void updateBook() {
        String bookId = input.readNonBlank("请输入要修改的图书编号: ");
        Book current = bookService.getActiveBook(bookId);
        io.println("当前图书：" + current.getBookId() + "《" + current.getTitle() + "》，作者："
                + current.getAuthor() + "，分类：" + current.getCategory() + "，馆藏总数：" + current.getTotalCopies());

        String isbnInput = input.readOptional("ISBN（当前：" + displayOrNone(current.getIsbn())
                + "；回车保持不变，输入 - 清空）: ");
        String newIsbn = isbnInput.isEmpty() ? current.getIsbn() : ("-".equals(isbnInput) ? null : isbnInput);

        String titleInput = input.readOptional("书名（当前：" + current.getTitle() + "；回车保持不变）: ");
        String newTitle = titleInput.isEmpty() ? current.getTitle() : titleInput;

        String authorInput = input.readOptional("作者（当前：" + current.getAuthor() + "；回车保持不变）: ");
        String newAuthor = authorInput.isEmpty() ? current.getAuthor() : authorInput;

        String categoryInput = input.readOptional("分类（当前：" + current.getCategory() + "；回车保持不变）: ");
        String newCategory = categoryInput.isEmpty() ? current.getCategory() : categoryInput;

        Integer totalInput = input.readOptionalInt(
                "馆藏总册数（当前：" + current.getTotalCopies() + "；回车保持不变）: ", 1, 9999);
        int newTotal = totalInput == null ? current.getTotalCopies() : totalInput;

        Book updated = bookService.updateBook(bookId, newIsbn, newTitle, newAuthor, newCategory, newTotal);
        io.println("[成功] 图书 " + updated.getBookId() + " 已修改，当前可借册数：" + updated.getAvailableCopies());
    }

    private void deleteBook() {
        String bookId = input.readNonBlank("请输入要删除的图书编号: ");
        Book current = bookService.getActiveBook(bookId);
        boolean confirmed = input.confirm("确认删除图书 " + current.getBookId() + "《" + current.getTitle()
                + "》吗？(y/N): ");
        if (!confirmed) {
            io.println("已取消。");
            return;
        }
        bookService.deleteBook(bookId);
        io.println("[成功] 图书 " + current.getBookId() + " 已删除（历史借阅记录仍保留）。");
    }

    private void registerReader() {
        String name = input.readNonBlank("姓名: ");
        String phone = input.readNonBlank("电话: ");
        String email = input.readOptional("邮箱（可选，直接回车跳过）: ");
        Reader reader = readerService.registerReader(name, phone, emptyToNull(email));
        io.println("[成功] 读者已注册，编号：" + reader.getReaderId() + "，注册日期：" + reader.getRegisteredDate());
    }

    private void listReaders() {
        List<Reader> readers = readerService.listActiveReaders();
        if (readers.isEmpty()) {
            io.println("暂无读者数据。");
            return;
        }
        io.println(ViewFormatter.formatReaders(readers));
    }

    private void searchReaders() {
        String keyword = input.readOptional("关键词（读者编号/姓名/电话，直接回车不限制）: ");
        List<Reader> readers = readerService.searchReaders(new ReaderSearchCriteria(keyword));
        if (readers.isEmpty()) {
            io.println("未找到符合条件的读者。");
            return;
        }
        io.println(ViewFormatter.formatReaders(readers));
    }

    private void updateReader() {
        String readerId = input.readNonBlank("请输入要修改的读者编号: ");
        Reader current = readerService.getActiveReader(readerId);
        io.println("当前读者：" + current.getReaderId() + "，" + current.getName() + "，电话：" + current.getPhone()
                + "，邮箱：" + displayOrNone(current.getEmail()));

        String nameInput = input.readOptional("姓名（当前：" + current.getName() + "；回车保持不变）: ");
        String newName = nameInput.isEmpty() ? current.getName() : nameInput;

        String phoneInput = input.readOptional("电话（当前：" + current.getPhone() + "；回车保持不变）: ");
        String newPhone = phoneInput.isEmpty() ? current.getPhone() : phoneInput;

        String emailInput = input.readOptional("邮箱（当前：" + displayOrNone(current.getEmail())
                + "；回车保持不变，输入 - 清空）: ");
        String newEmail = emailInput.isEmpty() ? current.getEmail() : ("-".equals(emailInput) ? null : emailInput);

        Reader updated = readerService.updateReader(readerId, newName, newPhone, newEmail);
        io.println("[成功] 读者 " + updated.getReaderId() + " 的资料已修改。");
    }

    private void deleteReader() {
        String readerId = input.readNonBlank("请输入要删除的读者编号: ");
        Reader current = readerService.getActiveReader(readerId);
        boolean confirmed = input.confirm("确认删除读者 " + current.getReaderId() + "（" + current.getName()
                + "）吗？(y/N): ");
        if (!confirmed) {
            io.println("已取消。");
            return;
        }
        readerService.deleteReader(readerId);
        io.println("[成功] 读者 " + current.getReaderId() + " 已删除（历史借阅记录仍保留）。");
    }

    private void borrowBook() {
        String readerId = input.readNonBlank("请输入读者编号: ");
        String bookId = input.readNonBlank("请输入图书编号: ");
        BorrowRecord record = borrowService.borrowBook(readerId, bookId);
        io.println("[成功] 借阅成功！记录编号：" + record.getRecordId() + "，借出时间："
                + ViewFormatter.formatDateTime(record.getBorrowedAt()) + "，应还日期：" + record.getDueDate());
    }

    private void returnBook() {
        String recordId = input.readNonBlank("请输入借阅记录编号: ");
        BorrowRecord record = borrowService.returnBook(recordId);
        printReturnSuccess(record);
    }

    private void searchRecords() {
        String readerId = input.readOptional("读者编号（直接回车不限制）: ");
        String bookId = input.readOptional("图书编号（直接回车不限制）: ");
        int statusChoice = input.readInt("状态筛选（0 全部，1 借阅中，2 逾期未还，3 已归还）: ", 0, 3);
        BorrowStatus status = switch (statusChoice) {
            case 1 -> BorrowStatus.BORROWED;
            case 2 -> BorrowStatus.OVERDUE;
            case 3 -> BorrowStatus.RETURNED;
            default -> null;
        };
        List<BorrowRecord> records = borrowService.searchRecords(
                emptyToNull(readerId), emptyToNull(bookId), status);
        if (records.isEmpty()) {
            io.println("未找到符合条件的借阅记录。");
            return;
        }
        io.println(ViewFormatter.formatRecords(records, bookService, readerService, LocalDate.now(clock)));
    }

    private void printReturnSuccess(BorrowRecord record) {
        io.println("[成功] 归还成功！记录编号：" + record.getRecordId()
                + "，归还时间：" + ViewFormatter.formatDateTime(record.getReturnedAt())
                + "，逾期天数：" + record.getOverdueDays()
                + "，罚款：" + record.getFine().toPlainString() + " 元");
    }

    private static String displayOrNone(String value) {
        return value == null ? "未填写" : value;
    }

    private static String emptyToNull(String value) {
        return value == null || value.isEmpty() ? null : value;
    }
}
