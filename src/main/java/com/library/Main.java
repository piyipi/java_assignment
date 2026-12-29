package com.library;

import com.library.config.BusinessRules;
import com.library.config.ConfigLoader;
import com.library.exception.LibraryException;
import com.library.repository.CsvBookRepository;
import com.library.repository.CsvBorrowRecordRepository;
import com.library.repository.CsvFileTransaction;
import com.library.repository.CsvReaderRepository;
import com.library.repository.FileCommitCoordinator;
import com.library.service.BookService;
import com.library.service.BorrowService;
import com.library.service.LibraryIntegrityValidator;
import com.library.service.ReaderService;
import com.library.ui.ConsoleApp;
import com.library.ui.ConsoleIO;
import com.library.ui.StreamConsoleIO;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Clock;
import java.util.Arrays;

/**
 * 程序唯一组装入口。
 *
 * <p>负责解析命令行参数、加载配置与 CSV 数据、执行跨文件一致性校验、按依赖顺序组装仓储/
 * 服务/控制台，并将结果映射为进程退出码：0 正常退出或 EOF，1 启动/数据/未预期错误，2 参数错误。</p>
 */
public final class Main {

    private static final Path DEFAULT_CONFIG_FILE = Paths.get("config", "library.properties");
    private static final Path DEFAULT_DATA_DIR = Paths.get("data");

    private Main() {
    }

    /**
     * 程序入口。
     *
     * @param args 命令行参数，仅支持可选的 {@code --data-dir <目录>}
     */
    public static void main(String[] args) {
        int exitCode = run(args, Clock.systemDefaultZone(), StreamConsoleIO.standard(), DEFAULT_CONFIG_FILE);
        System.exit(exitCode);
    }

    /**
     * 可测试的运行入口：注入时钟、控制台与配置文件路径，返回退出码而不终止 JVM。
     *
     * @param args       命令行参数
     * @param clock      业务时钟
     * @param io         控制台输入输出
     * @param configFile 配置文件路径
     * @return 进程退出码
     */
    static int run(String[] args, Clock clock, ConsoleIO io, Path configFile) {
        Path dataDir;
        try {
            dataDir = parseDataDir(args);
        } catch (IllegalArgumentException e) {
            io.println("[参数错误] " + e.getMessage());
            printUsage(io);
            return 2;
        }

        try {
            BusinessRules rules = new ConfigLoader().load(configFile);
            CsvBookRepository bookRepository = new CsvBookRepository(dataDir.resolve("books.csv"));
            CsvReaderRepository readerRepository = new CsvReaderRepository(dataDir.resolve("readers.csv"));
            CsvBorrowRecordRepository recordRepository =
                    new CsvBorrowRecordRepository(dataDir.resolve("borrow-records.csv"));
            LibraryIntegrityValidator.validate(bookRepository, readerRepository, recordRepository);

            FileCommitCoordinator commitCoordinator = new CsvFileTransaction();
            BookService bookService = new BookService(bookRepository, recordRepository, commitCoordinator);
            ReaderService readerService =
                    new ReaderService(readerRepository, recordRepository, commitCoordinator, clock);
            BorrowService borrowService = new BorrowService(
                    bookRepository, readerRepository, recordRepository, rules, clock, commitCoordinator);

            ConsoleApp app = new ConsoleApp(bookService, readerService, borrowService, io, clock);
            return app.run();
        } catch (LibraryException e) {
            io.println("[启动失败] " + e.getMessage());
            return 1;
        } catch (RuntimeException e) {
            io.println("[系统错误] 系统发生未预期错误，程序终止。");
            return 1;
        }
    }

    private static Path parseDataDir(String[] args) {
        if (args == null || args.length == 0) {
            return DEFAULT_DATA_DIR;
        }
        if (args.length == 2 && "--data-dir".equals(args[0])) {
            String raw = args[1] == null ? "" : args[1].trim();
            if (raw.isEmpty()) {
                throw new IllegalArgumentException("--data-dir 后必须提供非空目录路径");
            }
            Path path;
            try {
                path = Paths.get(raw);
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("数据目录路径不合法：" + raw);
            }
            if (Files.exists(path) && !Files.isDirectory(path)) {
                throw new IllegalArgumentException("数据目录路径是文件而不是目录：" + raw);
            }
            return path;
        }
        throw new IllegalArgumentException("不支持的命令行参数：" + Arrays.toString(args));
    }

    private static void printUsage(ConsoleIO io) {
        io.println("用法：java -jar target/library-management-system.jar [--data-dir <数据目录>]");
        io.println("不指定 --data-dir 时默认使用当前工作目录下的 data/ 目录。");
    }
}
