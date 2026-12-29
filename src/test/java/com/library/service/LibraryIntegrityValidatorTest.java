package com.library.service;

import com.library.exception.DataAccessException;
import com.library.repository.CsvBookRepository;
import com.library.repository.CsvBorrowRecordRepository;
import com.library.repository.CsvReaderRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LibraryIntegrityValidatorTest {

    private static final String BOOKS_HEADER =
            "book_id,isbn,title,author,category,total_copies,available_copies,status";
    private static final String READERS_HEADER =
            "reader_id,name,phone,email,status,registered_date";
    private static final String RECORDS_HEADER =
            "record_id,book_id,reader_id,borrowed_at,due_date,returned_at,overdue_days,fine";

    @TempDir
    Path tempDir;

    private void writeAndValidate(String books, String readers, String records) throws IOException {
        Path booksFile = tempDir.resolve("books.csv");
        Path readersFile = tempDir.resolve("readers.csv");
        Path recordsFile = tempDir.resolve("borrow-records.csv");
        Files.writeString(booksFile, BOOKS_HEADER + "\n" + books, StandardCharsets.UTF_8);
        Files.writeString(readersFile, READERS_HEADER + "\n" + readers, StandardCharsets.UTF_8);
        Files.writeString(recordsFile, RECORDS_HEADER + "\n" + records, StandardCharsets.UTF_8);
        CsvBookRepository bookRepository = new CsvBookRepository(booksFile);
        CsvReaderRepository readerRepository = new CsvReaderRepository(readersFile);
        CsvBorrowRecordRepository recordRepository = new CsvBorrowRecordRepository(recordsFile);
        LibraryIntegrityValidator.validate(bookRepository, readerRepository, recordRepository);
    }

    private DataAccessException validateExpectingFailure(String books, String readers, String records)
            throws IOException {
        return assertThrows(DataAccessException.class, () -> writeAndValidate(books, readers, records));
    }

    @Test
    void shouldPass_whenAllCrossEntityInvariantsHold() throws IOException {
        String books = """
                B000001,9787111123456,图书一,作者,分类,2,1,ACTIVE
                B000002,,图书二,作者,分类,1,1,ACTIVE
                B000003,9787111123457,已删除图书,作者,分类,1,0,DELETED
                """;
        String readers = """
                R000001,张三,13800138000,,ACTIVE,2026-01-01
                R000002,李四,13900139000,,DELETED,2026-01-01
                """;
        String records = """
                BR000001,B000001,R000001,2026-01-01T09:00:00,2026-01-31,,0,0.00
                BR000002,B000003,R000002,2026-01-01T09:00:00,2026-01-31,2026-02-01T09:00:00,1,0.50
                """;

        assertDoesNotThrow(() -> writeAndValidate(books, readers, records));
    }

    @Test
    void shouldRejectDuplicateIsbnAcrossActiveAndDeletedBooks() throws IOException {
        DataAccessException error = validateExpectingFailure("""
                B000001,9787111123456,图书一,作者,分类,1,1,ACTIVE
                B000002,9787111123456,已删除图书,作者,分类,1,0,DELETED
                """, "", "");

        assertTrue(error.getMessage().contains("ISBN"));
        assertTrue(error.getMessage().contains("B000001"));
        assertTrue(error.getMessage().contains("B000002"));
    }

    @Test
    void shouldRejectRecordReferencingMissingBookOrReader() throws IOException {
        DataAccessException missingBook = validateExpectingFailure(
                "", "R000001,张三,13800138000,,ACTIVE,2026-01-01\n",
                "BR000001,B000009,R000001,2026-01-01T09:00:00,2026-01-31,,0,0.00\n");
        assertTrue(missingBook.getMessage().contains("BR000001"));
        assertTrue(missingBook.getMessage().contains("B000009"));
        assertTrue(missingBook.getMessage().contains("不存在的图书"));

        DataAccessException missingReader = validateExpectingFailure(
                "B000001,,图书,作者,分类,1,0,ACTIVE\n", "",
                "BR000001,B000001,R000009,2026-01-01T09:00:00,2026-01-31,,0,0.00\n");
        assertTrue(missingReader.getMessage().contains("R000009"));
        assertTrue(missingReader.getMessage().contains("不存在的读者"));
    }

    @Test
    void shouldRejectActiveRecordReferencingDeletedBookOrReader() throws IOException {
        DataAccessException deletedBook = validateExpectingFailure("""
                B000001,,已删除,作者,分类,1,0,DELETED
                """, "R000001,张三,13800138000,,ACTIVE,2026-01-01\n",
                "BR000001,B000001,R000001,2026-01-01T09:00:00,2026-01-31,,0,0.00\n");
        assertTrue(deletedBook.getMessage().contains("已删除的图书"));
        assertTrue(deletedBook.getMessage().contains("B000001"));

        DataAccessException deletedReader = validateExpectingFailure("""
                B000001,,图书,作者,分类,1,0,ACTIVE
                """, "R000001,张三,13800138000,,DELETED,2026-01-01\n",
                "BR000001,B000001,R000001,2026-01-01T09:00:00,2026-01-31,,0,0.00\n");
        assertTrue(deletedReader.getMessage().contains("已删除的读者"));
        assertTrue(deletedReader.getMessage().contains("R000001"));
    }

    @Test
    void shouldRejectDuplicateActiveLoansForSameReaderAndBook() throws IOException {
        DataAccessException error = validateExpectingFailure("""
                B000001,,图书,作者,分类,2,0,ACTIVE
                """, "R000001,张三,13800138000,,ACTIVE,2026-01-01\n", """
                BR000001,B000001,R000001,2026-01-01T09:00:00,2026-01-31,,0,0.00
                BR000002,B000001,R000001,2026-01-02T09:00:00,2026-02-01,,0,0.00
                """);

        assertTrue(error.getMessage().contains("多条未归还记录"));
        assertTrue(error.getMessage().contains("R000001"));
        assertTrue(error.getMessage().contains("B000001"));
    }

    @Test
    void shouldRejectInventoryMismatchAndDeletedBookWithRemainingStock() throws IOException {
        DataAccessException mismatch = validateExpectingFailure("""
                B000001,,图书,作者,分类,2,2,ACTIVE
                """, "R000001,张三,13800138000,,ACTIVE,2026-01-01\n",
                "BR000001,B000001,R000001,2026-01-01T09:00:00,2026-01-31,,0,0.00\n");
        assertTrue(mismatch.getMessage().contains("库存不一致"));
        assertTrue(mismatch.getMessage().contains("可借册数应为 1"));
        assertTrue(mismatch.getMessage().contains("实际为 2"));

        DataAccessException deletedWithStock = validateExpectingFailure("""
                B000001,,已删除,作者,分类,1,1,DELETED
                """, "", "");
        assertTrue(deletedWithStock.getMessage().contains("已删除图书"));
        assertTrue(deletedWithStock.getMessage().contains("可借册数必须为 0"));
    }
}
