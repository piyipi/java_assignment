package com.library.model;

import com.library.exception.ValidationException;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReaderTest {

    private static final LocalDate REGISTERED = LocalDate.of(2026, 1, 1);

    @Test
    void shouldCreateActiveReader_whenFieldsValid() {
        Reader reader = new Reader("R000001", " 张三 ", " 138-0013-8000 ", " zhangsan@example.com ", REGISTERED);

        assertEquals("R000001", reader.getReaderId());
        assertEquals("张三", reader.getName());
        assertEquals("138-0013-8000", reader.getPhone());
        assertEquals("zhangsan@example.com", reader.getEmail());
        assertEquals(ReaderStatus.ACTIVE, reader.getStatus());
        assertEquals(REGISTERED, reader.getRegisteredDate());
        assertTrue(reader.isActive());
    }

    @Test
    void shouldNormalizeBlankEmailToNull_whenConstructing() {
        Reader reader = new Reader("R000001", "李四", "+86 138 0013 8000", "   ", REGISTERED);

        assertNull(reader.getEmail());
        assertEquals("+86 138 0013 8000", reader.getPhone());
    }

    @Test
    void shouldRejectInvalidFields_whenConstructingReader() {
        assertThrows(ValidationException.class,
                () -> new Reader("R1", "张三", "13800138000", null, REGISTERED));
        assertThrows(ValidationException.class,
                () -> new Reader("R000001", " ", "13800138000", null, REGISTERED));
        assertThrows(ValidationException.class,
                () -> new Reader("R000001", "张三", "1234", null, REGISTERED));
        assertThrows(ValidationException.class,
                () -> new Reader("R000001", "张三", "abc12345", null, REGISTERED));
        assertThrows(ValidationException.class,
                () -> new Reader("R000001", "张三", "+------", null, REGISTERED));
        assertThrows(ValidationException.class,
                () -> new Reader("R000001", "张三", "13800138000", "not-an-email", REGISTERED));
        assertThrows(ValidationException.class,
                () -> new Reader("R000001", "张三", "13800138000", "a".repeat(101) + "@x.com", REGISTERED));
        assertThrows(ValidationException.class,
                () -> new Reader("R000001", "张三", "13800138000", null, null));
    }

    @Test
    void shouldUpdateContactIncludingClearingEmail_whenActive() {
        Reader reader = new Reader("R000001", "张三", "13800138000", "a@example.com", REGISTERED);

        reader.updateContact("李四", "13900139000", null);

        assertEquals("李四", reader.getName());
        assertEquals("13900139000", reader.getPhone());
        assertNull(reader.getEmail());
        assertEquals(REGISTERED, reader.getRegisteredDate());
    }

    @Test
    void shouldRejectDelete_whenActiveLoansExist() {
        Reader reader = new Reader("R000001", "张三", "13800138000", null, REGISTERED);

        assertThrows(IllegalArgumentException.class, () -> reader.markDeleted(1));
        assertEquals(ReaderStatus.ACTIVE, reader.getStatus());
    }

    @Test
    void shouldMarkDeletedAndRejectFurtherOperations_whenNoActiveLoans() {
        Reader reader = new Reader("R000001", "张三", "13800138000", null, REGISTERED);

        reader.markDeleted(0);

        assertEquals(ReaderStatus.DELETED, reader.getStatus());
        assertFalse(reader.isActive());
        assertThrows(IllegalArgumentException.class,
                () -> reader.updateContact("李四", "13900139000", null));
        assertThrows(IllegalArgumentException.class, () -> reader.markDeleted(0));
    }

    @Test
    void shouldIsolateCopy_whenCopyModified() {
        Reader original = new Reader("R000001", "张三", "13800138000", "a@example.com", REGISTERED);

        Reader copy = original.copy();
        copy.updateContact("李四", "13900139000", null);

        assertEquals("张三", original.getName());
        assertEquals("a@example.com", original.getEmail());
        assertEquals("李四", copy.getName());
        assertNull(copy.getEmail());
    }

    @Test
    void shouldRestoreReaderWithGivenStatus() {
        Reader restored = Reader.restore("R000001", "张三", "13800138000", null, ReaderStatus.DELETED, REGISTERED);

        assertEquals(ReaderStatus.DELETED, restored.getStatus());
        assertEquals(REGISTERED, restored.getRegisteredDate());
        assertThrows(ValidationException.class,
                () -> Reader.restore("R000001", "张三", "13800138000", null, null, REGISTERED));
    }
}
