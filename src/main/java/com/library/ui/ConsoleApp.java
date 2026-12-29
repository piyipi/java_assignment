package com.library.ui;

import com.library.exception.LibraryException;
import com.library.model.Reader;
import com.library.service.BookService;
import com.library.service.BorrowService;
import com.library.service.ReaderService;

import java.time.Clock;
import java.util.Objects;

/**
 * 图书馆管理系统控制台应用入口。
 *
 * <p>展示主菜单、进入管理员端或读者端；捕获输入结束信号后以正常退出码返回。
 * 具体业务错误由各子菜单在本地捕获并展示，不会退出程序。</p>
 */
public final class ConsoleApp {

    private final BookService bookService;
    private final ReaderService readerService;
    private final BorrowService borrowService;
    private final ConsoleIO io;
    private final InputReader input;
    private final Clock clock;

    /**
     * 创建控制台应用。
     *
     * @param bookService   图书服务
     * @param readerService 读者服务
     * @param borrowService 借阅服务
     * @param io            输入输出抽象
     * @param clock         业务时钟（用于展示派生状态）
     */
    public ConsoleApp(BookService bookService, ReaderService readerService, BorrowService borrowService,
                      ConsoleIO io, Clock clock) {
        this.bookService = Objects.requireNonNull(bookService, "图书服务不能为空");
        this.readerService = Objects.requireNonNull(readerService, "读者服务不能为空");
        this.borrowService = Objects.requireNonNull(borrowService, "借阅服务不能为空");
        this.io = Objects.requireNonNull(io, "控制台 IO 不能为空");
        this.clock = Objects.requireNonNull(clock, "时钟不能为空");
        this.input = new InputReader(io);
    }

    /**
     * 运行主菜单循环，直到选择退出或输入结束。
     *
     * @return 退出码：正常退出或输入结束恒为 {@code 0}
     */
    public int run() {
        try {
            while (true) {
                io.println();
                io.println("========== 图书馆管理系统 ==========");
                io.println("1. 管理员端");
                io.println("2. 读者端");
                io.println("0. 退出");
                int choice = input.readInt("请选择: ", 0, 2);
                switch (choice) {
                    case 1 -> new AdminMenu(bookService, readerService, borrowService, io, input, clock).run();
                    case 2 -> enterReaderMenu();
                    case 0 -> {
                        io.println("感谢使用，再见。");
                        return 0;
                    }
                    default -> {
                        // 不会到达。
                    }
                }
            }
        } catch (InputReader.EndOfInputException e) {
            io.println();
            io.println("输入已结束，系统退出。");
            return 0;
        }
    }

    private void enterReaderMenu() {
        String readerId = input.readNonBlank("请输入读者编号（输入 0 返回主菜单）: ");
        if ("0".equals(readerId)) {
            return;
        }
        try {
            Reader reader = readerService.getActiveReader(readerId);
            io.println("欢迎，" + reader.getName() + "（" + reader.getReaderId() + "）！");
            new ReaderMenu(reader, bookService, readerService, borrowService, io, input, clock).run();
        } catch (LibraryException e) {
            ViewFormatter.printError(io, e);
        }
    }
}
