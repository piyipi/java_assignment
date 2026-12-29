package com.library.repository;

import com.library.exception.DataAccessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CsvFileTransactionTest {

    @TempDir
    Path tempDir;

    @Test
    void shouldWriteNewFilesAndCreateParentDirectories_whenTargetsMissing() throws IOException {
        Path first = tempDir.resolve("nested/dir/a.csv");
        Path second = tempDir.resolve("nested/dir/b.csv");

        new CsvFileTransaction().commit(List.of(
                new CsvFilePayload(first, "a\n"),
                new CsvFilePayload(second, "b\n")));

        assertEquals("a\n", Files.readString(first, StandardCharsets.UTF_8));
        assertEquals("b\n", Files.readString(second, StandardCharsets.UTF_8));
        assertFalse(Files.exists(tempDir.resolve("nested/dir/a.csv.tmp")));
        assertFalse(Files.exists(tempDir.resolve("nested/dir/a.csv.bak")));
    }

    @Test
    void shouldReplaceExistingFilesAndRemoveTemporaryFiles() throws IOException {
        Path first = tempDir.resolve("a.csv");
        Path second = tempDir.resolve("b.csv");
        Files.writeString(first, "old-a", StandardCharsets.UTF_8);
        Files.writeString(second, "old-b", StandardCharsets.UTF_8);

        new CsvFileTransaction().commit(List.of(
                new CsvFilePayload(first, "new-a"),
                new CsvFilePayload(second, "new-b")));

        assertEquals("new-a", Files.readString(first, StandardCharsets.UTF_8));
        assertEquals("new-b", Files.readString(second, StandardCharsets.UTF_8));
        assertFalse(Files.exists(tempDir.resolve("a.csv.tmp")));
        assertFalse(Files.exists(tempDir.resolve("b.csv.tmp")));
        assertFalse(Files.exists(tempDir.resolve("a.csv.bak")));
        assertFalse(Files.exists(tempDir.resolve("b.csv.bak")));
    }

    @Test
    void shouldRollbackAllReplacedFilesAndRestoreMemoryTargets_whenSecondReplaceFails() throws IOException {
        Path first = tempDir.resolve("a.csv");
        Path second = tempDir.resolve("b.csv");
        Files.writeString(first, "old-a", StandardCharsets.UTF_8);
        Files.writeString(second, "old-b", StandardCharsets.UTF_8);
        AtomicInteger calls = new AtomicInteger();
        CsvFileTransaction failing = new CsvFileTransaction((source, target) -> {
            if (calls.incrementAndGet() == 2) {
                throw new IOException("模拟第二个文件替换失败");
            }
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        });

        DataAccessException error = assertThrows(DataAccessException.class, () -> failing.commit(List.of(
                new CsvFilePayload(first, "new-a"),
                new CsvFilePayload(second, "new-b"))));

        assertTrue(error.getMessage().contains("已回滚"));
        assertEquals("old-a", Files.readString(first, StandardCharsets.UTF_8));
        assertEquals("old-b", Files.readString(second, StandardCharsets.UTF_8));
        assertNoLeftovers(tempDir, "a.csv", "b.csv");
    }

    @Test
    void shouldDeleteNewlyCreatedFirstFile_whenSecondReplaceFails() throws IOException {
        Path first = tempDir.resolve("a.csv");
        Path second = tempDir.resolve("b.csv");
        Files.writeString(second, "old-b", StandardCharsets.UTF_8);
        AtomicInteger calls = new AtomicInteger();
        CsvFileTransaction failing = new CsvFileTransaction((source, target) -> {
            if (calls.incrementAndGet() == 2) {
                throw new IOException("模拟替换失败");
            }
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        });

        assertThrows(DataAccessException.class, () -> failing.commit(List.of(
                new CsvFilePayload(first, "new-a"),
                new CsvFilePayload(second, "new-b"))));

        assertFalse(Files.exists(first));
        assertEquals("old-b", Files.readString(second, StandardCharsets.UTF_8));
        assertNoLeftovers(tempDir, "a.csv", "b.csv");
    }

    @Test
    void shouldLeaveOriginalUntouched_whenStagingFailsForLaterTargetDirectory() throws IOException {
        Path first = tempDir.resolve("a.csv");
        Files.writeString(first, "old-a", StandardCharsets.UTF_8);
        Path directoryTarget = tempDir.resolve("b.csv");
        Files.createDirectory(directoryTarget);

        DataAccessException error = assertThrows(DataAccessException.class,
                () -> new CsvFileTransaction().commit(List.of(
                        new CsvFilePayload(first, "new-a"),
                        new CsvFilePayload(directoryTarget, "new-b"))));

        assertTrue(error.getMessage().contains("数据未修改"));
        assertEquals("old-a", Files.readString(first, StandardCharsets.UTF_8));
        assertFalse(Files.exists(tempDir.resolve("a.csv.tmp")));
        assertTrue(Files.isDirectory(directoryTarget));
    }

    @Test
    void shouldRejectDuplicateTargetPaths_whenCommitting() throws IOException {
        Path target = tempDir.resolve("a.csv");
        Files.writeString(target, "old", StandardCharsets.UTF_8);

        assertThrows(DataAccessException.class, () -> new CsvFileTransaction().commit(List.of(
                new CsvFilePayload(target, "new-1"),
                new CsvFilePayload(target.toAbsolutePath().normalize(), "new-2"))));

        assertEquals("old", Files.readString(target, StandardCharsets.UTF_8));
        assertFalse(Files.exists(tempDir.resolve("a.csv.tmp")));
    }

    @Test
    void shouldTreatEmptyPayloadsAsNoOp() {
        new CsvFileTransaction().commit(List.of());
    }

    private static void assertNoLeftovers(Path dir, String... fileNames) {
        for (String name : fileNames) {
            assertFalse(Files.exists(dir.resolve(name + ".tmp")), name + ".tmp 应被清理");
            assertFalse(Files.exists(dir.resolve(name + ".bak")), name + ".bak 应被清理");
        }
    }
}
