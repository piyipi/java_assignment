package com.library;

import com.library.ui.ConsoleIO;
import com.library.ui.StreamConsoleIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MainTest {

    @TempDir
    Path tempDir;

    private record RunResult(int exitCode, String output) {
    }

    private RunResult runMain(String[] args, String script, Path configFile) {
        StringWriter output = new StringWriter();
        ConsoleIO io = new StreamConsoleIO(new StringReader(script), new PrintWriter(output, true));
        Clock clock = Clock.fixed(Instant.parse("2026-01-01T09:00:00Z"), ZoneOffset.UTC);
        int exitCode = Main.run(args, clock, io, configFile);
        return new RunResult(exitCode, output.toString().replace("\r\n", "\n"));
    }

    private Path missingConfig() {
        return tempDir.resolve("missing.properties");
    }

    @Test
    void shouldReturnExitCode2AndUsage_whenArgumentsInvalid() {
        Path dataDirFile = tempDir.resolve("not-a-directory.txt");
        try {
            Files.writeString(dataDirFile, "x", StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }

        RunResult unknown = runMain(new String[]{"--unknown"}, "0\n", missingConfig());
        assertEquals(2, unknown.exitCode());
        assertTrue(unknown.output().contains("[参数错误]"));
        assertTrue(unknown.output().contains("用法："));

        RunResult missingValue = runMain(new String[]{"--data-dir"}, "0\n", missingConfig());
        assertEquals(2, missingValue.exitCode());

        RunResult blankValue = runMain(new String[]{"--data-dir", " "}, "0\n", missingConfig());
        assertEquals(2, blankValue.exitCode());

        RunResult extra = runMain(new String[]{"--data-dir", tempDir.toString(), "extra"}, "0\n", missingConfig());
        assertEquals(2, extra.exitCode());

        RunResult fileAsDir = runMain(new String[]{"--data-dir", dataDirFile.toString()}, "0\n", missingConfig());
        assertEquals(2, fileAsDir.exitCode());
        assertTrue(fileAsDir.output().contains("不是目录"));
    }

    @Test
    void shouldReturnExitCode1_whenConfigInvalid() throws Exception {
        Path config = tempDir.resolve("bad.properties");
        Files.writeString(config, "unknown.key=1\n", StandardCharsets.UTF_8);
        Path dataDir = tempDir.resolve("data");

        RunResult result = runMain(new String[]{"--data-dir", dataDir.toString()}, "0\n", config);

        assertEquals(1, result.exitCode());
        assertTrue(result.output().contains("[启动失败]"));
        assertTrue(result.output().contains("unknown.key"));
        assertFalse(Files.exists(dataDir.resolve("books.csv")));
    }

    @Test
    void shouldReturnExitCode1AndKeepCorruptFile_whenHeaderInvalid() throws Exception {
        Path dataDir = tempDir.resolve("corrupt-data");
        Files.createDirectories(dataDir);
        Path books = dataDir.resolve("books.csv");
        Files.writeString(books, "wrong,header\n1,2\n", StandardCharsets.UTF_8);

        RunResult result = runMain(new String[]{"--data-dir", dataDir.toString()}, "0\n", missingConfig());

        assertEquals(1, result.exitCode());
        assertTrue(result.output().contains("[启动失败]"));
        assertTrue(result.output().contains("表头不匹配"));
        assertEquals("wrong,header\n1,2\n", Files.readString(books, StandardCharsets.UTF_8));
    }

    @Test
    void shouldReturnExitCode1_whenCrossFileInvariantBroken() throws Exception {
        Path dataDir = tempDir.resolve("inconsistent-data");
        Files.createDirectories(dataDir);
        Files.writeString(dataDir.resolve("books.csv"),
                "book_id,isbn,title,author,category,total_copies,available_copies,status\n"
                        + "B000001,,图书,作者,分类,2,1,ACTIVE\n", StandardCharsets.UTF_8);
        Files.writeString(dataDir.resolve("readers.csv"),
                "reader_id,name,phone,email,status,registered_date\n", StandardCharsets.UTF_8);
        Files.writeString(dataDir.resolve("borrow-records.csv"),
                "record_id,book_id,reader_id,borrowed_at,due_date,returned_at,overdue_days,fine\n",
                StandardCharsets.UTF_8);

        RunResult result = runMain(new String[]{"--data-dir", dataDir.toString()}, "0\n", missingConfig());

        assertEquals(1, result.exitCode());
        assertTrue(result.output().contains("[启动失败]"));
        assertTrue(result.output().contains("库存不一致"));
        assertTrue(result.output().contains("B000001"));
    }

    @Test
    void shouldStartWithEmptyDataDirectoryAndExitZero_whenMissingFiles() {
        Path dataDir = tempDir.resolve("fresh-data");

        RunResult result = runMain(new String[]{"--data-dir", dataDir.toString()}, "0\n", missingConfig());

        assertEquals(0, result.exitCode());
        assertTrue(result.output().contains("感谢使用，再见。"));
        assertFalse(Files.exists(dataDir.resolve("books.csv")));
        assertFalse(Files.exists(dataDir.resolve("readers.csv")));
        assertFalse(Files.exists(dataDir.resolve("borrow-records.csv")));
    }

    @Test
    void shouldExitZeroWithMessage_whenInputEndsImmediately() {
        Path dataDir = tempDir.resolve("eof-data");

        RunResult result = runMain(new String[]{"--data-dir", dataDir.toString()}, "", missingConfig());

        assertEquals(0, result.exitCode());
        assertTrue(result.output().contains("输入已结束，系统退出。"));
    }

    @Test
    void shouldApplyLoadedConfigToServices_whenConfigFilePresent() throws Exception {
        Path config = tempDir.resolve("custom.properties");
        Files.writeString(config, "loan.period-days=7\nfine.daily-rate=1.50\n", StandardCharsets.UTF_8);
        Path dataDir = tempDir.resolve("configured-data");
        String script = String.join("\n",
                "1", "1", "1", "", "配置测试图书", "作者", "分类", "1", "0",
                "2", "1", "张三", "13800138000", "", "0",
                "3", "1", "R000001", "B000001", "0",
                "0", "0") + "\n";

        RunResult result = runMain(new String[]{"--data-dir", dataDir.toString()}, script, config);

        assertEquals(0, result.exitCode());
        assertTrue(result.output().contains("借阅成功！记录编号：BR000001"));
        assertTrue(result.output().contains("应还日期：2026-01-08"));
        String records = Files.readString(dataDir.resolve("borrow-records.csv"), StandardCharsets.UTF_8);
        assertTrue(records.contains("BR000001,B000001,R000001,2026-01-01T09:00:00,2026-01-08,,0,0.00"));
    }
}
