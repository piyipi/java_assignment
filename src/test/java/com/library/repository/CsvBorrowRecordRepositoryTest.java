package com.library.repository;

import com.library.exception.DataAccessException;
import com.library.model.BorrowRecord;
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

class CsvBorrowRecordRepositoryTest {

    private static final String HEADER =
            "record_id,book_id,reader_id,borrowed_at,due_date,returned_at,overdue_days,fine";

    @TempDir
    Path tempDir;

    private Path file() {
        return tempDir.resolve("borrow-records.csv");
    }

    private Path write(String content) throws IOException {
        Path file = file();
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }

    @Test
    void shouldLoadEmpty_whenFileMissingOrHeaderOnly() throws IOException {
        assertTrue(new CsvBorrowRecordRepository(file()).findAll().isEmpty());
        write(HEADER + "\n");
        assertTrue(new CsvBorrowRecordRepository(file()).findAll().isEmpty());
    }

    @Test
    void shouldRoundTripActiveAndReturnedRecords_withFixedFormat() throws IOException {
        LocalDateTime borrowedAt = LocalDateTime.of(2026, 1, 1, 9, 0, 0);
        LocalDate dueDate = LocalDate.of(2026, 1, 31);
        CsvBorrowRecordRepository repository = new CsvBorrowRecordRepository(file());
        repository.put(new BorrowRecord("BR000002", "B000002", "R000002", borrowedAt, dueDate));
        repository.put(BorrowRecord.restore("BR000001", "B000001", "R000001", borrowedAt, dueDate,
                LocalDateTime.of(2026, 2, 2, 10, 30, 15), 2, new BigDecimal("1.00")));
        new CsvFileTransaction().commit(List.of(repository.prepareWrite()));

        List<String> lines = Files.readAllLines(file(), StandardCharsets.UTF_8);
        assertEquals(HEADER, lines.get(0));
        assertEquals("BR000001,B000001,R000001,2026-01-01T09:00:00,2026-01-31,2026-02-02T10:30:15,2,1.00",
                lines.get(1));
        assertEquals("BR000002,B000002,R000002,2026-01-01T09:00:00,2026-01-31,,0,0.00", lines.get(2));

        CsvBorrowRecordRepository reloaded = new CsvBorrowRecordRepository(file());
        BorrowRecord returned = reloaded.findById("BR000001").orElseThrow();
        BorrowRecord active = reloaded.findById("BR000002").orElseThrow();
        assertEquals(LocalDateTime.of(2026, 2, 2, 10, 30, 15), returned.getReturnedAt());
        assertEquals(2, returned.getOverdueDays());
        assertEquals(new BigDecimal("1.00"), returned.getFine());
        assertNull(active.getReturnedAt());
        assertEquals(0, active.getOverdueDays());
        assertEquals(new BigDecimal("0.00"), active.getFine());
    }

    @Test
    void shouldGenerateNextIdAndRestoreSnapshot() {
        CsvBorrowRecordRepository repository = new CsvBorrowRecordRepository(file());
        LocalDateTime borrowedAt = LocalDateTime.of(2026, 1, 1, 9, 0, 0);
        LocalDate dueDate = LocalDate.of(2026, 1, 31);
        repository.put(new BorrowRecord("BR000004", "B000001", "R000001", borrowedAt, dueDate));

        assertEquals("BR000005", repository.nextId());
        List<BorrowRecord> snapshot = repository.snapshot();
        repository.put(new BorrowRecord("BR000006", "B000001", "R000002", borrowedAt, dueDate));
        repository.restore(snapshot);

        assertEquals(1, repository.findAll().size());
        assertEquals("BR000004", repository.findAll().get(0).getRecordId());
        assertTrue(repository.findById(null).isEmpty());
    }

    @Test
    void shouldRejectInconsistentRowData_whenLoadingFile() throws IOException {
        DataAccessException wrongOverdue = assertThrows(DataAccessException.class,
                () -> new CsvBorrowRecordRepository(write(HEADER + "\n"
                        + "BR000001,B000001,R000001,2026-01-01T09:00:00,2026-01-31,"
                        + "2026-02-02T10:00:00,3,1.50\n")));
        assertTrue(wrongOverdue.getMessage().contains("第 2 行"));
        assertTrue(wrongOverdue.getMessage().contains("逾期天数"));

        DataAccessException fractionalSeconds = assertThrows(DataAccessException.class,
                () -> new CsvBorrowRecordRepository(write(HEADER + "\n"
                        + "BR000001,B000001,R000001,2026-01-01T09:00:00.5,2026-01-31,,0,0.00\n")));
        assertTrue(fractionalSeconds.getMessage().contains("第 2 行"));

        DataAccessException nonZeroFine = assertThrows(DataAccessException.class,
                () -> new CsvBorrowRecordRepository(write(HEADER + "\n"
                        + "BR000001,B000001,R000001,2026-01-01T09:00:00,2026-01-31,,0,0.50\n")));
        assertTrue(nonZeroFine.getMessage().contains("第 2 行"));

        DataAccessException fineScale = assertThrows(DataAccessException.class,
                () -> new CsvBorrowRecordRepository(write(HEADER + "\n"
                        + "BR000001,B000001,R000001,2026-01-01T09:00:00,2026-01-31,"
                        + "2026-02-02T10:00:00,2,1.000\n")));
        assertTrue(fineScale.getMessage().contains("第 2 行"));

        DataAccessException badNumber = assertThrows(DataAccessException.class,
                () -> new CsvBorrowRecordRepository(write(HEADER + "\n"
                        + "BR000001,B000001,R000001,2026-01-01T09:00:00,2026-01-31,,abc,0.00\n")));
        assertTrue(badNumber.getMessage().contains("第 2 行"));
    }

    @Test
    void shouldRejectDuplicateIdWrongColumnsAndMissingHeader_whenLoadingFile() throws IOException {
        String row = "BR000001,B000001,R000001,2026-01-01T09:00:00,2026-01-31,,0,0.00\n";
        DataAccessException duplicate = assertThrows(DataAccessException.class,
                () -> new CsvBorrowRecordRepository(write(HEADER + "\n" + row + row)));
        assertTrue(duplicate.getMessage().contains("第 3 行"));
        assertTrue(duplicate.getMessage().contains("重复借阅记录编号"));

        DataAccessException columns = assertThrows(DataAccessException.class,
                () -> new CsvBorrowRecordRepository(write(HEADER + "\nBR000001,B000001\n")));
        assertTrue(columns.getMessage().contains("列数错误"));

        DataAccessException header = assertThrows(DataAccessException.class,
                () -> new CsvBorrowRecordRepository(write("record_id,book_id\n")));
        assertTrue(header.getMessage().contains("表头不匹配"));
    }

    @Test
    void shouldRejectInvalidPath_whenConstructing() {
        assertThrows(DataAccessException.class, () -> new CsvBorrowRecordRepository(null));
        assertThrows(DataAccessException.class, () -> new CsvBorrowRecordRepository(tempDir));
    }
}
