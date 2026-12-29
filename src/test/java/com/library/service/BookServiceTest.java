package com.library.service;

import com.library.exception.BusinessException;
import com.library.exception.DataAccessException;
import com.library.exception.ValidationException;
import com.library.model.Book;
import com.library.model.BookSearchCriteria;
import com.library.model.BookStatus;
import com.library.model.Reader;
import com.library.repository.FileCommitCoordinator;
import com.library.support.TestFixture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BookServiceTest {

    @TempDir
    Path tempDir;

    private TestFixture fx;

    @BeforeEach
    void setUp() {
        fx = TestFixture.create(tempDir);
    }

    private static List<String> ids(List<Book> books) {
        return books.stream().map(Book::getBookId).toList();
    }

    @Test
    void shouldAddBookNormalizeFieldsAndPersist_whenValid() throws IOException {
        Book first = fx.bookService.addBook("978-7-111-12345-6", "  Java 编程思想  ", "Bruce Eckel", "计算机", 2);
        Book second = fx.bookService.addBook("", "C# 入门", "Alice", "计算机", 1);

        assertEquals("B000001", first.getBookId());
        assertEquals("9787111123456", first.getIsbn());
        assertEquals("Java 编程思想", first.getTitle());
        assertEquals(2, first.getTotalCopies());
        assertEquals(2, first.getAvailableCopies());
        assertEquals(BookStatus.ACTIVE, first.getStatus());
        assertEquals("B000002", second.getBookId());
        assertEquals(null, second.getIsbn());

        String content = Files.readString(fx.booksFile, StandardCharsets.UTF_8);
        assertTrue(content.contains("B000001,9787111123456,Java 编程思想,Bruce Eckel,计算机,2,2,ACTIVE"));
        assertTrue(content.contains("B000002,,C# 入门,Alice,计算机,1,1,ACTIVE"));
    }

    @Test
    void shouldRejectDuplicateIsbnIncludingDeletedBooks_whenAdding() {
        Book first = fx.bookService.addBook("9787111123456", "图书一", "作者", "分类", 1);

        BusinessException duplicate = assertThrows(BusinessException.class,
                () -> fx.bookService.addBook("978-7-111-12345-6", "图书二", "作者", "分类", 1));
        assertTrue(duplicate.getMessage().contains("ISBN 已存在"));
        assertTrue(duplicate.getMessage().contains("B000001"));

        fx.bookService.deleteBook(first.getBookId());
        assertThrows(BusinessException.class,
                () -> fx.bookService.addBook("9787111123456", "图书三", "作者", "分类", 1));

        Book next = fx.bookService.addBook(null, "图书四", "作者", "分类", 1);
        assertEquals("B000002", next.getBookId());
        assertEquals(2, fx.bookRepository.findAll().size());
    }

    @Test
    void shouldRejectInvalidFieldsAndLeaveNoData_whenAddingBook() {
        assertThrows(ValidationException.class,
                () -> fx.bookService.addBook("123", "书名", "作者", "分类", 1));
        assertThrows(ValidationException.class,
                () -> fx.bookService.addBook(null, " ", "作者", "分类", 1));
        assertThrows(ValidationException.class,
                () -> fx.bookService.addBook(null, "书名", "作者", "分类", 0));
        assertThrows(ValidationException.class,
                () -> fx.bookService.addBook(null, "书名", "作者", "分类", 10000));

        assertTrue(fx.bookRepository.findAll().isEmpty());
        assertFalse(Files.exists(fx.booksFile));
    }

    @Test
    void shouldUpdateBookAndRecomputeAvailableCopies_whenTotalChanges() {
        Book book = fx.bookService.addBook("9787111123456", "原书名", "原作者", "原分类", 3);
        Reader reader = fx.registerReader("张三");
        fx.borrow(reader.getReaderId(), book.getBookId());

        Book updated = fx.bookService.updateBook(book.getBookId(), "978-7-111-12345-6", "新书名",
                "新作者", "新分类", 5);

        assertEquals("9787111123456", updated.getIsbn());
        assertEquals("新书名", updated.getTitle());
        assertEquals(5, updated.getTotalCopies());
        assertEquals(4, updated.getAvailableCopies());

        Book reduced = fx.bookService.updateBook(book.getBookId(), "", "新书名", "新作者", "新分类", 1);
        assertEquals(null, reduced.getIsbn());
        assertEquals(1, reduced.getTotalCopies());
        assertEquals(0, reduced.getAvailableCopies());

        TestFixture reloaded = TestFixture.reload(fx);
        Book persisted = reloaded.bookService.getActiveBook(book.getBookId());
        assertEquals(1, persisted.getTotalCopies());
        assertEquals(0, persisted.getAvailableCopies());
        assertEquals("新书名", persisted.getTitle());
    }

    @Test
    void shouldRejectUpdate_whenTotalBelowActiveLoansOrIsbnDuplicated() {
        Book first = fx.bookService.addBook("9787111123456", "图书一", "作者", "分类", 3);
        Book second = fx.bookService.addBook("9787111123457", "图书二", "作者", "分类", 2);
        Reader readerOne = fx.registerReader("张三");
        Reader readerTwo = fx.registerReader("李四");
        fx.borrow(readerOne.getReaderId(), first.getBookId());
        fx.borrow(readerTwo.getReaderId(), first.getBookId());

        BusinessException belowActive = assertThrows(BusinessException.class,
                () -> fx.bookService.updateBook(first.getBookId(), first.getIsbn(), first.getTitle(),
                        first.getAuthor(), first.getCategory(), 1));
        assertTrue(belowActive.getMessage().contains("未归还"));
        assertTrue(belowActive.getMessage().contains("2"));

        BusinessException duplicateIsbn = assertThrows(BusinessException.class,
                () -> fx.bookService.updateBook(second.getBookId(), first.getIsbn(), second.getTitle(),
                        second.getAuthor(), second.getCategory(), 2));
        assertTrue(duplicateIsbn.getMessage().contains("ISBN 已存在"));

        assertThrows(ValidationException.class,
                () -> fx.bookService.updateBook(first.getBookId(), first.getIsbn(), first.getTitle(),
                        first.getAuthor(), first.getCategory(), 0));

        Book persisted = TestFixture.reload(fx).bookService.getActiveBook(first.getBookId());
        assertEquals(3, persisted.getTotalCopies());
        assertEquals(1, persisted.getAvailableCopies());
    }

    @Test
    void shouldAllowKeepingOwnIsbn_whenUpdatingBook() {
        Book book = fx.bookService.addBook("9787111123456", "图书", "作者", "分类", 1);

        Book updated = fx.bookService.updateBook(book.getBookId(), "978-7-111-12345-6", "新书名",
                "作者", "分类", 1);

        assertEquals("9787111123456", updated.getIsbn());
        assertEquals("新书名", updated.getTitle());
    }

    @Test
    void shouldDeleteLogicallyAndHideFromNormalQueries_whenNoActiveLoans() {
        Book first = fx.bookService.addBook(null, "可删除", "作者", "分类", 2);
        Book second = fx.bookService.addBook(null, "保留", "作者", "分类", 1);

        fx.bookService.deleteBook(first.getBookId());

        assertEquals(BookStatus.DELETED, fx.bookRepository.findById(first.getBookId()).orElseThrow().getStatus());
        assertEquals(0, fx.bookRepository.findById(first.getBookId()).orElseThrow().getAvailableCopies());
        assertEquals(List.of(second.getBookId()), ids(fx.bookService.listActiveBooks()));
        assertEquals("可删除", fx.bookService.findBookIncludingDeleted(first.getBookId()).orElseThrow().getTitle());
        assertThrows(BusinessException.class, () -> fx.bookService.getActiveBook(first.getBookId()));
        assertThrows(BusinessException.class, () -> fx.bookService.deleteBook(first.getBookId()));
        assertThrows(BusinessException.class,
                () -> fx.bookService.updateBook(first.getBookId(), null, "新名", "作者", "分类", 1));

        Book addedLater = fx.bookService.addBook(null, "新书", "作者", "分类", 1);
        assertEquals("B000003", addedLater.getBookId());
        TestFixture reloaded = TestFixture.reload(fx);
        LibraryIntegrityValidator.validate(
                reloaded.bookRepository, reloaded.readerRepository, reloaded.recordRepository);
        assertEquals(List.of("B000002", "B000003"), ids(reloaded.bookService.listActiveBooks()));
        assertEquals(BookStatus.DELETED,
                reloaded.bookRepository.findById(first.getBookId()).orElseThrow().getStatus());
    }

    @Test
    void shouldRejectDelete_whenBookHasActiveLoans() {
        Book book = fx.bookService.addBook(null, "借出中", "作者", "分类", 2);
        Reader reader = fx.registerReader("张三");
        fx.borrow(reader.getReaderId(), book.getBookId());

        BusinessException error = assertThrows(BusinessException.class,
                () -> fx.bookService.deleteBook(book.getBookId()));

        assertTrue(error.getMessage().contains("未归还"));
        assertTrue(error.getMessage().contains("B000001"));
        assertEquals(BookStatus.ACTIVE, fx.bookService.getActiveBook(book.getBookId()).getStatus());
        assertEquals(1, fx.bookService.getActiveBook(book.getBookId()).getAvailableCopies());
    }

    @Test
    void shouldSearchByCombinedConditionsAndHideDeletedBooks() {
        Book java = fx.bookService.addBook("9787111123456", "Java 编程思想", "Bruce Eckel", "计算机", 2);
        Book csharp = fx.bookService.addBook(null, "C# 入门", "Alice", "计算机", 1);
        Book novel = fx.bookService.addBook(null, "百年孤独", "加西亚·马尔克斯", "文学", 1);
        Book deleted = fx.bookService.addBook(null, "被删除的文学书", "作者", "文学", 1);
        fx.bookService.deleteBook(deleted.getBookId());
        Reader reader = fx.registerReader("张三");
        fx.borrow(reader.getReaderId(), java.getBookId());
        fx.borrow(reader.getReaderId(), csharp.getBookId());

        assertEquals(List.of("B000001", "B000002", "B000003"),
                ids(fx.bookService.searchBooks(BookSearchCriteria.empty())));
        assertEquals(List.of("B000001"),
                ids(fx.bookService.searchBooks(new BookSearchCriteria("java", "", false))));
        assertEquals(List.of("B000002"),
                ids(fx.bookService.searchBooks(new BookSearchCriteria("ALICE", null, false))));
        assertEquals(List.of("B000001"),
                ids(fx.bookService.searchBooks(new BookSearchCriteria("9787111123456", "", false))));
        assertEquals(List.of("B000003"),
                ids(fx.bookService.searchBooks(new BookSearchCriteria("文学", "", false))));
        assertEquals(List.of("B000001", "B000002"),
                ids(fx.bookService.searchBooks(new BookSearchCriteria("", " 计算机 ", false))));
        assertEquals(List.of("B000001", "B000003"),
                ids(fx.bookService.searchBooks(new BookSearchCriteria("", "", true))));
        assertEquals(List.of("B000001"),
                ids(fx.bookService.searchBooks(new BookSearchCriteria("计算机", "", true))));
        assertTrue(fx.bookService.searchBooks(new BookSearchCriteria("不存在", "", false)).isEmpty());
    }

    @Test
    void shouldRaiseBusinessErrors_whenLookingUpMissingOrDeletedBook() {
        assertThrows(BusinessException.class, () -> fx.bookService.getActiveBook(" "));
        assertThrows(BusinessException.class, () -> fx.bookService.getActiveBook("B999999"));
        assertTrue(fx.bookService.findBookIncludingDeleted(null).isEmpty());
        assertTrue(fx.bookService.findBookIncludingDeleted("B999999").isEmpty());
    }

    @Test
    void shouldRollbackMemoryAndLeaveDiskUnchanged_whenCommitFails() throws IOException {
        Book existing = fx.bookService.addBook(null, "原有图书", "作者", "分类", 1);
        String originalContent = Files.readString(fx.booksFile, StandardCharsets.UTF_8);
        FileCommitCoordinator failing = payloads -> {
            throw new DataAccessException("模拟磁盘写入失败");
        };
        BookService failingService = new BookService(fx.bookRepository, fx.recordRepository, failing);

        assertThrows(DataAccessException.class,
                () -> failingService.addBook(null, "新增失败", "作者", "分类", 1));
        assertThrows(DataAccessException.class,
                () -> failingService.updateBook(existing.getBookId(), null, "修改失败", "作者", "分类", 2));
        assertThrows(DataAccessException.class,
                () -> failingService.deleteBook(existing.getBookId()));

        Book persistedInMemory = fx.bookRepository.findById(existing.getBookId()).orElseThrow();
        assertEquals("原有图书", persistedInMemory.getTitle());
        assertEquals(1, fx.bookRepository.findAll().size());
        assertEquals(BookStatus.ACTIVE, persistedInMemory.getStatus());
        assertEquals(originalContent, Files.readString(fx.booksFile, StandardCharsets.UTF_8));
    }
}
