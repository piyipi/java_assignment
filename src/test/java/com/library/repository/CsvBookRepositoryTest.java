package com.library.repository;

import com.library.exception.DataAccessException;
import com.library.model.Book;
import com.library.model.BookStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CsvBookRepositoryTest {

    private static final String HEADER =
            "book_id,isbn,title,author,category,total_copies,available_copies,status";

    @TempDir
    Path tempDir;

    private Path file() {
        return tempDir.resolve("books.csv");
    }

    private Path write(String content) throws IOException {
        Path file = file();
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }

    @Test
    void shouldLoadEmpty_whenFileMissingOrHeaderOnly() throws IOException {
        assertTrue(new CsvBookRepository(file()).findAll().isEmpty());

        write(HEADER + "\n");
        assertTrue(new CsvBookRepository(file()).findAll().isEmpty());
    }

    @Test
    void shouldRoundTripBookWithCommasAndQuotes_whenPreparedAndReloaded() throws IOException {
        CsvBookRepository repository = new CsvBookRepository(file());
        repository.put(new Book("B000001", "978-7-111-12345-6", "C语言, \"经典\"", "作者", "计算机", 3));
        new CsvFileTransaction().commit(List.of(repository.prepareWrite()));

        String content = Files.readString(file(), StandardCharsets.UTF_8);
        assertTrue(content.startsWith(HEADER + "\n"));
        assertTrue(content.contains("\"C语言, \"\"经典\"\"\""));

        CsvBookRepository reloaded = new CsvBookRepository(file());
        Book book = reloaded.findById("B000001").orElseThrow();
        assertEquals("9787111123456", book.getIsbn());
        assertEquals("C语言, \"经典\"", book.getTitle());
        assertEquals(3, book.getTotalCopies());
        assertEquals(3, book.getAvailableCopies());
        assertEquals(BookStatus.ACTIVE, book.getStatus());
    }

    @Test
    void shouldSortByIdAndIsolateCopies_whenReading() {
        CsvBookRepository repository = new CsvBookRepository(file());
        repository.put(new Book("B000002", null, "第二本", "作者", "分类", 1));
        repository.put(new Book("B000001", null, "第一本", "作者", "分类", 2));

        List<Book> all = repository.findAll();
        assertEquals(List.of("B000001", "B000002"), all.stream().map(Book::getBookId).toList());

        all.get(0).borrowCopy();
        assertEquals(2, repository.findById("B000001").orElseThrow().getAvailableCopies());
        assertTrue(repository.findById("B999999").isEmpty());
        assertTrue(repository.findById(null).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> repository.put(null));
    }

    @Test
    void shouldGenerateNextIdFromAllStoredIdsIncludingDeleted_whenNextId() {
        CsvBookRepository repository = new CsvBookRepository(file());
        repository.put(Book.restore("B000002", null, "正常", "作者", "分类", 1, 1, BookStatus.ACTIVE));
        repository.put(Book.restore("B000007", null, "已删除", "作者", "分类", 1, 0, BookStatus.DELETED));

        assertEquals("B000008", repository.nextId());
    }

    @Test
    void shouldRestoreSnapshotAndPersistDeletedStock_whenSnapshotRestored() throws IOException {
        CsvBookRepository repository = new CsvBookRepository(file());
        repository.put(Book.restore("B000001", null, "已删除", "作者", "分类", 2, 0, BookStatus.DELETED));
        List<Book> snapshot = repository.snapshot();
        repository.put(new Book("B000002", null, "新增", "作者", "分类", 1));

        repository.restore(snapshot);
        new CsvFileTransaction().commit(List.of(repository.prepareWrite()));

        CsvBookRepository reloaded = new CsvBookRepository(file());
        assertEquals(1, reloaded.findAll().size());
        assertNull(reloaded.findById("B000001").orElseThrow().getIsbn());
        assertEquals(0, reloaded.findById("B000001").orElseThrow().getAvailableCopies());
        assertEquals(BookStatus.DELETED, reloaded.findById("B000001").orElseThrow().getStatus());
    }

    @Test
    void shouldRejectDuplicateIdAndInvalidFields_whenLoadingFile() throws IOException {
        String row = "B000001,,书,作者,分类,1,1,ACTIVE\n";
        DataAccessException duplicate = assertThrows(DataAccessException.class,
                () -> new CsvBookRepository(write(HEADER + "\n" + row + row)));
        assertTrue(duplicate.getMessage().contains("第 3 行"));
        assertTrue(duplicate.getMessage().contains("重复图书编号"));
        assertTrue(duplicate.getMessage().contains(file().toString()));

        DataAccessException badStatus = assertThrows(DataAccessException.class,
                () -> new CsvBookRepository(write(HEADER + "\nB000001,,书,作者,分类,1,1,UNKNOWN\n")));
        assertTrue(badStatus.getMessage().contains("第 2 行"));

        DataAccessException badNumber = assertThrows(DataAccessException.class,
                () -> new CsvBookRepository(write(HEADER + "\nB000001,,书,作者,分类,abc,1,ACTIVE\n")));
        assertTrue(badNumber.getMessage().contains("第 2 行"));

        DataAccessException badStock = assertThrows(DataAccessException.class,
                () -> new CsvBookRepository(write(HEADER + "\nB000001,,书,作者,分类,1,2,ACTIVE\n")));
        assertTrue(badStock.getMessage().contains("第 2 行"));
    }

    @Test
    void shouldRejectWrongColumnsHeaderAndBlankLine_whenLoadingFile() throws IOException {
        DataAccessException columns = assertThrows(DataAccessException.class,
                () -> new CsvBookRepository(write(HEADER + "\nB000001,,书,作者\n")));
        assertTrue(columns.getMessage().contains("列数错误"));

        DataAccessException header = assertThrows(DataAccessException.class,
                () -> new CsvBookRepository(write("book_id,isbn\n")));
        assertTrue(header.getMessage().contains("表头不匹配"));

        DataAccessException blankLine = assertThrows(DataAccessException.class,
                () -> new CsvBookRepository(write(HEADER + "\n\n")));
        assertTrue(blankLine.getMessage().contains("空行"));
    }

    @Test
    void shouldRejectInvalidPath_whenConstructing() {
        assertThrows(DataAccessException.class, () -> new CsvBookRepository(null));
        assertThrows(DataAccessException.class, () -> new CsvBookRepository(tempDir));
        assertNull(new CsvBookRepository(file()).findById("B000001").orElse(null));
    }
}
