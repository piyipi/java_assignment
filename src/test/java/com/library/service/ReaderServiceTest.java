package com.library.service;

import com.library.exception.BusinessException;
import com.library.exception.DataAccessException;
import com.library.exception.ValidationException;
import com.library.model.Book;
import com.library.model.BorrowRecord;
import com.library.model.Reader;
import com.library.model.ReaderSearchCriteria;
import com.library.model.ReaderStatus;
import com.library.repository.FileCommitCoordinator;
import com.library.support.MutableClock;
import com.library.support.TestFixture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReaderServiceTest {

    @TempDir
    Path tempDir;

    private TestFixture fx;

    @BeforeEach
    void setUp() {
        fx = TestFixture.create(tempDir);
    }

    private static List<String> ids(List<Reader> readers) {
        return readers.stream().map(Reader::getReaderId).toList();
    }

    @Test
    void shouldRegisterReaderUsingClockDateAndPersist() throws IOException {
        Reader first = fx.readerService.registerReader(" 张三 ", "138-0013-8000", " zhangsan@example.com ");
        fx.clock.set("2026-01-03T08:00:00");
        Reader second = fx.readerService.registerReader("李四", "+86 139 0013 9000", "");

        assertEquals("R000001", first.getReaderId());
        assertEquals("张三", first.getName());
        assertEquals("138-0013-8000", first.getPhone());
        assertEquals("zhangsan@example.com", first.getEmail());
        assertEquals(LocalDate.of(2026, 1, 1), first.getRegisteredDate());
        assertEquals(ReaderStatus.ACTIVE, first.getStatus());
        assertEquals("R000002", second.getReaderId());
        assertNull(second.getEmail());
        assertEquals(LocalDate.of(2026, 1, 3), second.getRegisteredDate());

        String content = Files.readString(fx.readersFile, StandardCharsets.UTF_8);
        assertTrue(content.contains("R000001,张三,138-0013-8000,zhangsan@example.com,ACTIVE,2026-01-01"));
        assertTrue(content.contains("R000002,李四,+86 139 0013 9000,,ACTIVE,2026-01-03"));

        TestFixture reloaded = TestFixture.reload(fx);
        assertEquals(2, reloaded.readerService.listActiveReaders().size());
    }

    @Test
    void shouldRejectInvalidFieldsAndLeaveNoData_whenRegistering() {
        assertThrows(ValidationException.class,
                () -> fx.readerService.registerReader(" ", "13800138000", null));
        assertThrows(ValidationException.class,
                () -> fx.readerService.registerReader("张三", "abc", null));
        assertThrows(ValidationException.class,
                () -> fx.readerService.registerReader("张三", "13800138000", "bad-email"));

        assertTrue(fx.readerRepository.findAll().isEmpty());
        assertFalse(Files.exists(fx.readersFile));
    }

    @Test
    void shouldUpdateReaderAndClearEmail_whenActive() {
        Reader reader = fx.readerService.registerReader("张三", "13800138000", "zhangsan@example.com");

        Reader updated = fx.readerService.updateReader(reader.getReaderId(), "李四", "13900139000", null);

        assertEquals("李四", updated.getName());
        assertEquals("13900139000", updated.getPhone());
        assertNull(updated.getEmail());
        assertEquals(LocalDate.of(2026, 1, 1), updated.getRegisteredDate());
        TestFixture reloaded = TestFixture.reload(fx);
        Reader persisted = reloaded.readerService.getActiveReader(reader.getReaderId());
        assertEquals("李四", persisted.getName());
        assertNull(persisted.getEmail());
    }

    @Test
    void shouldRejectUpdate_whenFieldsInvalidOrReaderDeleted() {
        Reader reader = fx.readerService.registerReader("张三", "13800138000", null);
        assertThrows(ValidationException.class,
                () -> fx.readerService.updateReader(reader.getReaderId(), "张三", "bad", null));
        assertEquals("13800138000", fx.readerService.getActiveReader(reader.getReaderId()).getPhone());

        fx.readerService.deleteReader(reader.getReaderId());
        assertThrows(BusinessException.class,
                () -> fx.readerService.updateReader(reader.getReaderId(), "李四", "13900139000", null));
        assertThrows(BusinessException.class, () -> fx.readerService.getActiveReader("R999999"));
    }

    @Test
    void shouldDeleteLogicallyAndHideFromQueries_whenNoActiveLoans() {
        Reader first = fx.readerService.registerReader("可删除", "13800138000", null);
        Reader second = fx.readerService.registerReader("保留", "13900139000", null);

        fx.readerService.deleteReader(first.getReaderId());

        assertEquals(ReaderStatus.DELETED, fx.readerRepository.findById(first.getReaderId()).orElseThrow().getStatus());
        assertEquals(List.of(second.getReaderId()), ids(fx.readerService.listActiveReaders()));
        assertEquals("可删除", fx.readerService.findReaderIncludingDeleted(first.getReaderId()).orElseThrow().getName());
        assertThrows(BusinessException.class, () -> fx.readerService.getActiveReader(first.getReaderId()));
        assertThrows(BusinessException.class, () -> fx.readerService.deleteReader(first.getReaderId()));

        Reader later = fx.readerService.registerReader("新读者", "13700137000", null);
        assertEquals("R000003", later.getReaderId());
        TestFixture reloaded = TestFixture.reload(fx);
        LibraryIntegrityValidator.validate(
                reloaded.bookRepository, reloaded.readerRepository, reloaded.recordRepository);
        assertEquals(List.of("R000002", "R000003"), ids(reloaded.readerService.listActiveReaders()));
        assertEquals(ReaderStatus.DELETED,
                reloaded.readerRepository.findById(first.getReaderId()).orElseThrow().getStatus());
    }

    @Test
    void shouldRejectDelete_whenReaderHasActiveLoansAndAllowAfterReturn() {
        Reader reader = fx.readerService.registerReader("张三", "13800138000", null);
        Book book = fx.addBook("图书");
        BorrowRecord record = fx.borrow(reader.getReaderId(), book.getBookId());

        BusinessException error = assertThrows(BusinessException.class,
                () -> fx.readerService.deleteReader(reader.getReaderId()));
        assertTrue(error.getMessage().contains("未归还"));
        assertTrue(error.getMessage().contains("R000001"));
        assertEquals(ReaderStatus.ACTIVE, fx.readerService.getActiveReader(reader.getReaderId()).getStatus());

        fx.borrowService.returnBook(record.getRecordId());
        fx.readerService.deleteReader(reader.getReaderId());

        assertEquals(ReaderStatus.DELETED,
                fx.readerRepository.findById(reader.getReaderId()).orElseThrow().getStatus());
        assertTrue(fx.borrowService.listReaderHistory(reader.getReaderId()).get(0).isReturned());
        assertEquals("张三", fx.readerService.findReaderIncludingDeleted(reader.getReaderId()).orElseThrow().getName());
    }

    @Test
    void shouldSearchByKeywordAcrossIdNameAndPhone_andHideDeleted() {
        Reader zhang = fx.readerService.registerReader("张三", "13800138000", null);
        fx.readerService.registerReader("李四", "13900139000", null);
        Reader deleted = fx.readerService.registerReader("王五", "13700137000", null);
        fx.readerService.deleteReader(deleted.getReaderId());

        assertEquals(List.of("R000001", "R000002"),
                ids(fx.readerService.searchReaders(new ReaderSearchCriteria(" "))));
        assertEquals(List.of(zhang.getReaderId()),
                ids(fx.readerService.searchReaders(new ReaderSearchCriteria("张"))));
        assertEquals(List.of("R000002"),
                ids(fx.readerService.searchReaders(new ReaderSearchCriteria("1390013"))));
        assertEquals(List.of("R000001"),
                ids(fx.readerService.searchReaders(new ReaderSearchCriteria("r000001"))));
        assertTrue(fx.readerService.searchReaders(new ReaderSearchCriteria("王五")).isEmpty());
        assertTrue(fx.readerService.findReaderIncludingDeleted("").isEmpty());
    }

    @Test
    void shouldRollbackMemoryAndDisk_whenCommitFails() throws IOException {
        Reader existing = fx.readerService.registerReader("原有读者", "13800138000", "a@example.com");
        String originalContent = Files.readString(fx.readersFile, StandardCharsets.UTF_8);
        FileCommitCoordinator failing = payloads -> {
            throw new DataAccessException("模拟保存失败");
        };
        ReaderService failingService = new ReaderService(
                fx.readerRepository, fx.recordRepository, failing, new MutableClock("2026-01-01T09:00:00"));

        assertThrows(DataAccessException.class,
                () -> failingService.registerReader("新增失败", "13900139000", null));
        assertThrows(DataAccessException.class,
                () -> failingService.updateReader(existing.getReaderId(), "修改失败", "13900139000", null));
        assertThrows(DataAccessException.class,
                () -> failingService.deleteReader(existing.getReaderId()));

        assertEquals(1, fx.readerRepository.findAll().size());
        Reader inMemory = fx.readerRepository.findById(existing.getReaderId()).orElseThrow();
        assertEquals("原有读者", inMemory.getName());
        assertEquals(ReaderStatus.ACTIVE, inMemory.getStatus());
        assertEquals(originalContent, Files.readString(fx.readersFile, StandardCharsets.UTF_8));
    }
}
