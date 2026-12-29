package com.library;

import com.library.support.MutableClock;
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
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EndToEndTest {

    @TempDir
    Path tempDir;

    private record RunResult(int exitCode, String output) {
    }

    private RunResult runMain(Path dataDir, MutableClock clock, String script) {
        StringWriter output = new StringWriter();
        ConsoleIO io = new StreamConsoleIO(new StringReader(script), new PrintWriter(output, true));
        int exitCode = Main.run(
                new String[]{"--data-dir", dataDir.toString()},
                clock,
                io,
                tempDir.resolve("missing.properties"));
        return new RunResult(exitCode, output.toString().replace("\r\n", "\n"));
    }

    private static String script(String... lines) {
        return String.join("\n", lines) + "\n";
    }

    @Test
    void shouldRunFullAdminToReaderOverdueReturnFlowAcrossRestarts() throws Exception {
        Path dataDir = tempDir.resolve("e2e-data");
        MutableClock clock = new MutableClock("2026-01-01T09:00:00");

        String adminScript = script(
                "1", "1", "1",
                "978-7-111-12345-6", "测试图书, \"含逗号\"", "测试作者", "计算机", "1",
                "0",
                "2", "1", "张三", "13800138000", "zhangsan@example.com",
                "0",
                "3", "1", "R000001", "B000001",
                "0", "0", "0");
        RunResult firstRun = runMain(dataDir, clock, adminScript);

        assertEquals(0, firstRun.exitCode());
        assertTrue(firstRun.output().contains("图书已新增，编号：B000001"));
        assertTrue(firstRun.output().contains("读者已注册，编号：R000001"));
        assertTrue(firstRun.output().contains("借阅成功！记录编号：BR000001"));
        assertTrue(firstRun.output().contains("应还日期：2026-01-31"));
        String booksCsv = Files.readString(dataDir.resolve("books.csv"), StandardCharsets.UTF_8);
        assertTrue(booksCsv.contains("\"测试图书, \"\"含逗号\"\"\""));
        assertEquals("2026-01-01T09:00:00", Files.readString(dataDir.resolve("borrow-records.csv"),
                StandardCharsets.UTF_8).lines().toList().get(1).split(",")[3]);

        clock.set("2026-02-02T10:30:15");
        String readerScript = script(
                "2", "R000001",
                "4",
                "3", "BR000001",
                "5",
                "0", "0");
        RunResult secondRun = runMain(dataDir, clock, readerScript);

        assertEquals(0, secondRun.exitCode());
        assertTrue(secondRun.output().contains("逾期未还"));
        assertTrue(secondRun.output().contains("归还成功！记录编号：BR000001"));
        assertTrue(secondRun.output().contains("逾期天数：2"));
        assertTrue(secondRun.output().contains("罚款：1.00 元"));
        assertTrue(secondRun.output().contains("已归还"));
        String recordsCsv = Files.readString(dataDir.resolve("borrow-records.csv"), StandardCharsets.UTF_8);
        assertTrue(recordsCsv.contains(
                "BR000001,B000001,R000001,2026-01-01T09:00:00,2026-01-31,2026-02-02T10:30:15,2,1.00"));

        String thirdScript = script("2", "R000001", "5", "0", "0");
        RunResult thirdRun = runMain(dataDir, clock, thirdScript);

        assertEquals(0, thirdRun.exitCode());
        assertTrue(thirdRun.output().contains("已归还"));
        assertTrue(thirdRun.output().contains("1.00"));
        assertTrue(thirdRun.output().contains("测试图书, \"含逗号\""));

        try (Stream<Path> files = Files.list(dataDir)) {
            List<String> names = files.map(path -> path.getFileName().toString()).sorted().toList();
            assertEquals(List.of("books.csv", "borrow-records.csv", "readers.csv"), names);
        }
        assertFalse(Files.exists(dataDir.resolve("books.csv.tmp")));
        assertFalse(Files.exists(dataDir.resolve("borrow-records.csv.bak")));
    }
}
