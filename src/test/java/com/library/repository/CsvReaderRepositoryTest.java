package com.library.repository;

import com.library.exception.DataAccessException;
import com.library.model.Reader;
import com.library.model.ReaderStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CsvReaderRepositoryTest {

    private static final String HEADER = "reader_id,name,phone,email,status,registered_date";

    @TempDir
    Path tempDir;

    private Path file() {
        return tempDir.resolve("readers.csv");
    }

    private Path write(String content) throws IOException {
        Path file = file();
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }

    @Test
    void shouldLoadEmpty_whenFileMissingOrHeaderOnly() throws IOException {
        assertTrue(new CsvReaderRepository(file()).findAll().isEmpty());
        write(HEADER + "\n");
        assertTrue(new CsvReaderRepository(file()).findAll().isEmpty());
    }

    @Test
    void shouldRoundTripActiveAndDeletedReadersWithOptionalEmail() throws IOException {
        CsvReaderRepository repository = new CsvReaderRepository(file());
        repository.put(new Reader("R000002", "李四, \"小李\"", "13900139000", null, LocalDate.of(2026, 1, 2)));
        repository.put(Reader.restore("R000001", "张三", "13800138000", "zhangsan@example.com",
                ReaderStatus.DELETED, LocalDate.of(2026, 1, 1)));
        new CsvFileTransaction().commit(List.of(repository.prepareWrite()));

        String content = Files.readString(file(), StandardCharsets.UTF_8);
        assertTrue(content.startsWith(HEADER + "\n"));
        assertTrue(content.contains("\"李四, \"\"小李\"\"\",13900139000,,ACTIVE,2026-01-02"));
        assertTrue(content.contains("R000001,张三,13800138000,zhangsan@example.com,DELETED,2026-01-01"));

        CsvReaderRepository reloaded = new CsvReaderRepository(file());
        List<Reader> readers = reloaded.findAll();
        assertEquals(List.of("R000001", "R000002"), readers.stream().map(Reader::getReaderId).toList());
        assertEquals(ReaderStatus.DELETED, readers.get(0).getStatus());
        assertEquals("李四, \"小李\"", readers.get(1).getName());
        assertEquals(LocalDate.of(2026, 1, 2), readers.get(1).getRegisteredDate());
    }

    @Test
    void shouldGenerateNextIdIncludingDeletedAndIsolateCopies() {
        CsvReaderRepository repository = new CsvReaderRepository(file());
        repository.put(Reader.restore("R000005", "删除", "13800138000", null,
                ReaderStatus.DELETED, LocalDate.of(2026, 1, 1)));
        repository.put(new Reader("R000003", "正常", "13900139000", null, LocalDate.of(2026, 1, 1)));

        assertEquals("R000006", repository.nextId());
        Reader found = repository.findById("R000003").orElseThrow();
        found.updateContact("改名", "13900139001", "x@y.com");
        assertEquals("正常", repository.findById("R000003").orElseThrow().getName());
        assertTrue(repository.findById("R999999").isEmpty());
    }

    @Test
    void shouldRejectCorruptRows_whenLoadingFile() throws IOException {
        DataAccessException badDate = assertThrows(DataAccessException.class,
                () -> new CsvReaderRepository(write(HEADER + "\nR000001,张三,13800138000,,ACTIVE,2026-13-40\n")));
        assertTrue(badDate.getMessage().contains("第 2 行"));

        DataAccessException badStatus = assertThrows(DataAccessException.class,
                () -> new CsvReaderRepository(write(HEADER + "\nR000001,张三,13800138000,,LOCKED,2026-01-01\n")));
        assertTrue(badStatus.getMessage().contains("第 2 行"));

        DataAccessException duplicate = assertThrows(DataAccessException.class,
                () -> new CsvReaderRepository(write(HEADER + "\n"
                        + "R000001,张三,13800138000,,ACTIVE,2026-01-01\n"
                        + "R000001,李四,13900139000,,ACTIVE,2026-01-01\n")));
        assertTrue(duplicate.getMessage().contains("第 3 行"));
        assertTrue(duplicate.getMessage().contains("重复读者编号"));

        DataAccessException columns = assertThrows(DataAccessException.class,
                () -> new CsvReaderRepository(write(HEADER + "\nR000001,张三\n")));
        assertTrue(columns.getMessage().contains("列数错误"));
    }

    @Test
    void shouldRejectInvalidPath_whenConstructing() {
        assertThrows(DataAccessException.class, () -> new CsvReaderRepository(null));
        assertThrows(DataAccessException.class, () -> new CsvReaderRepository(tempDir));
    }
}
