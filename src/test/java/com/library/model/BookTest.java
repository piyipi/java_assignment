package com.library.model;

import com.library.exception.ValidationException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BookTest {

    @Test
    void shouldCreateActiveBookWithFullStock_whenFieldsValid() {
        Book book = new Book("B000001", "978-7-111-12345-6", "  Java 核心  ", " 作者甲 ", " 计算机 ", 3);

        assertEquals("B000001", book.getBookId());
        assertEquals("9787111123456", book.getIsbn());
        assertEquals("Java 核心", book.getTitle());
        assertEquals("作者甲", book.getAuthor());
        assertEquals("计算机", book.getCategory());
        assertEquals(3, book.getTotalCopies());
        assertEquals(3, book.getAvailableCopies());
        assertEquals(BookStatus.ACTIVE, book.getStatus());
        assertTrue(book.isActive());
    }

    @Test
    void shouldNormalizeIsbnAndOptionalBlank_whenConstructing() {
        Book noIsbn = new Book("B000001", "   ", "书名", "作者", "分类", 1);
        Book isbn10 = new Book("B000002", "0-306-40615-x", "书名", "作者", "分类", 1);

        assertNull(noIsbn.getIsbn());
        assertEquals("030640615X", isbn10.getIsbn());
    }

    @Test
    void shouldRejectInvalidFields_whenConstructingBook() {
        assertThrows(ValidationException.class,
                () -> new Book("B1", null, "书名", "作者", "分类", 1));
        assertThrows(ValidationException.class,
                () -> new Book("B000001", "123", "书名", "作者", "分类", 1));
        assertThrows(ValidationException.class,
                () -> new Book("B000001", null, "   ", "作者", "分类", 1));
        assertThrows(ValidationException.class,
                () -> new Book("B000001", null, "书".repeat(101), "作者", "分类", 1));
        assertThrows(ValidationException.class,
                () -> new Book("B000001", null, "书名\n第二行", "作者", "分类", 1));
        assertThrows(ValidationException.class,
                () -> new Book("B000001", null, "书名", "作者", "分类", 0));
        assertThrows(ValidationException.class,
                () -> new Book("B000001", null, "书名", "作者", "分类", 10000));
    }

    @Test
    void shouldRecomputeAvailableCopies_whenUpdatingWithActiveLoans() {
        Book book = new Book("B000001", null, "书名", "作者", "分类", 5);

        book.updateInfo("9787111123456", "新书名", "新作者", "新分类", 4, 2);

        assertEquals("9787111123456", book.getIsbn());
        assertEquals("新书名", book.getTitle());
        assertEquals(4, book.getTotalCopies());
        assertEquals(2, book.getAvailableCopies());
    }

    @Test
    void shouldRejectUpdate_whenNewTotalBelowActiveLoans() {
        Book book = new Book("B000001", null, "书名", "作者", "分类", 5);

        assertThrows(IllegalArgumentException.class,
                () -> book.updateInfo(null, "书名", "作者", "分类", 2, 3));
        assertEquals(5, book.getTotalCopies());
        assertEquals(5, book.getAvailableCopies());
    }

    @Test
    void shouldDecreaseAndIncreaseStock_whenBorrowAndReturnCopies() {
        Book book = new Book("B000001", null, "书名", "作者", "分类", 2);

        book.borrowCopy();
        assertEquals(1, book.getAvailableCopies());
        book.returnCopy();
        assertEquals(2, book.getAvailableCopies());
    }

    @Test
    void shouldRejectBorrow_whenNoAvailableCopies() {
        Book book = new Book("B000001", null, "书名", "作者", "分类", 1);
        book.borrowCopy();

        assertThrows(IllegalArgumentException.class, book::borrowCopy);
        assertEquals(0, book.getAvailableCopies());
    }

    @Test
    void shouldRejectReturn_whenAvailableAlreadyEqualsTotal() {
        Book book = new Book("B000001", null, "书名", "作者", "分类", 1);

        assertThrows(IllegalArgumentException.class, book::returnCopy);
        assertEquals(1, book.getAvailableCopies());
    }

    @Test
    void shouldRejectDelete_whenActiveLoansExist() {
        Book book = new Book("B000001", null, "书名", "作者", "分类", 1);

        assertThrows(IllegalArgumentException.class, () -> book.markDeleted(1));
        assertEquals(BookStatus.ACTIVE, book.getStatus());
    }

    @Test
    void shouldSetDeletedAndZeroStock_whenMarkDeletedWithoutActiveLoans() {
        Book book = new Book("B000001", null, "书名", "作者", "分类", 3);

        book.markDeleted(0);

        assertEquals(BookStatus.DELETED, book.getStatus());
        assertEquals(0, book.getAvailableCopies());
        assertFalse(book.isActive());
        assertThrows(IllegalArgumentException.class, book::borrowCopy);
        assertThrows(IllegalArgumentException.class,
                () -> book.updateInfo(null, "书名", "作者", "分类", 3, 0));
        assertThrows(IllegalArgumentException.class, () -> book.markDeleted(0));
    }

    @Test
    void shouldIsolateCopy_whenOriginalOrCopyMutated() {
        Book original = new Book("B000001", null, "书名", "作者", "分类", 2);

        Book copy = original.copy();
        copy.borrowCopy();
        copy.markDeleted(0);

        assertEquals(2, original.getAvailableCopies());
        assertEquals(BookStatus.ACTIVE, original.getStatus());
        assertEquals(0, copy.getAvailableCopies());
        assertEquals(BookStatus.DELETED, copy.getStatus());
    }

    @Test
    void shouldRestoreDeletedBookWithZeroStock_andRejectInvalidSnapshot() {
        Book restored = Book.restore("B000001", null, "书名", "作者", "分类", 3, 0, BookStatus.DELETED);
        assertEquals(BookStatus.DELETED, restored.getStatus());
        assertEquals(0, restored.getAvailableCopies());

        assertThrows(ValidationException.class,
                () -> Book.restore("B000001", null, "书名", "作者", "分类", 3, 4, BookStatus.ACTIVE));
        assertThrows(ValidationException.class,
                () -> Book.restore("B000001", null, "书名", "作者", "分类", 3, 1, null));
    }
}
