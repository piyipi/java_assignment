package com.library.model;

import com.library.exception.ValidationException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BorrowRecordTest {

    private static final LocalDateTime BORROWED_AT = LocalDateTime.of(2026, 1, 1, 9, 0, 0);
    private static final LocalDate DUE_DATE = LocalDate.of(2026, 1, 31);
    private static final BigDecimal DAILY_FINE = new BigDecimal("0.50");

    private BorrowRecord newRecord() {
        return new BorrowRecord("BR000001", "B000001", "R000001", BORROWED_AT, DUE_DATE);
    }

    @Test
    void shouldCreateUnreturnedRecordWithZeroOverdueAndFine_whenConstructed() {
        BorrowRecord record = newRecord();

        assertEquals("BR000001", record.getRecordId());
        assertEquals("B000001", record.getBookId());
        assertEquals("R000001", record.getReaderId());
        assertEquals(BORROWED_AT, record.getBorrowedAt());
        assertEquals(DUE_DATE, record.getDueDate());
        assertNull(record.getReturnedAt());
        assertEquals(0, record.getOverdueDays());
        assertEquals(new BigDecimal("0.00"), record.getFine());
        assertFalse(record.isReturned());
    }

    @Test
    void shouldTruncateNanosToSeconds_whenConstructing() {
        BorrowRecord record = new BorrowRecord("BR000001", "B000001", "R000001",
                LocalDateTime.of(2026, 1, 1, 9, 0, 0, 987_654_321), DUE_DATE);

        assertEquals(LocalDateTime.of(2026, 1, 1, 9, 0, 0), record.getBorrowedAt());
    }

    @Test
    void shouldRejectInvalidFields_whenConstructingRecord() {
        assertThrows(ValidationException.class,
                () -> new BorrowRecord("BR1", "B000001", "R000001", BORROWED_AT, DUE_DATE));
        assertThrows(ValidationException.class,
                () -> new BorrowRecord("BR000001", "X000001", "R000001", BORROWED_AT, DUE_DATE));
        assertThrows(ValidationException.class,
                () -> new BorrowRecord("BR000001", "B000001", "R000001", null, DUE_DATE));
        assertThrows(ValidationException.class,
                () -> new BorrowRecord("BR000001", "B000001", "R000001", BORROWED_AT, null));
        assertThrows(ValidationException.class,
                () -> new BorrowRecord("BR000001", "B000001", "R000001", BORROWED_AT,
                        LocalDate.of(2025, 12, 31)));
    }

    @Test
    void shouldDeriveBorrowedOverdueAndReturnedStatuses_byDateBoundary() {
        BorrowRecord record = newRecord();

        assertEquals(BorrowStatus.BORROWED, record.statusOn(LocalDate.of(2026, 1, 30)));
        assertEquals(BorrowStatus.BORROWED, record.statusOn(DUE_DATE));
        assertEquals(BorrowStatus.OVERDUE, record.statusOn(LocalDate.of(2026, 2, 1)));
        assertFalse(record.isOverdue(DUE_DATE));
        assertTrue(record.isOverdue(LocalDate.of(2026, 2, 1)));
        assertEquals(0, record.overdueDaysOn(DUE_DATE));
        assertEquals(1, record.overdueDaysOn(LocalDate.of(2026, 2, 1)));
        assertEquals(5, record.overdueDaysOn(LocalDate.of(2026, 2, 5)));
    }

    @Test
    void shouldChargeNoFine_whenReturnedOnDueDate() {
        BorrowRecord record = newRecord();

        record.markReturned(LocalDateTime.of(2026, 1, 31, 23, 59, 59), DAILY_FINE);

        assertTrue(record.isReturned());
        assertEquals(0, record.getOverdueDays());
        assertEquals(new BigDecimal("0.00"), record.getFine());
        assertEquals(BorrowStatus.RETURNED, record.statusOn(LocalDate.of(2026, 3, 1)));
    }

    @Test
    void shouldChargeOneDayFine_whenReturnedAtNextDayMidnight() {
        BorrowRecord record = newRecord();

        record.markReturned(LocalDateTime.of(2026, 2, 1, 0, 0, 0), DAILY_FINE);

        assertEquals(1, record.getOverdueDays());
        assertEquals(new BigDecimal("0.50"), record.getFine());
        assertEquals(BorrowStatus.RETURNED, record.statusOn(LocalDate.of(2026, 1, 31)));
    }

    @Test
    void shouldChargeTwoDaysFine_whenReturnedTwoDaysLate() {
        BorrowRecord record = newRecord();

        record.markReturned(LocalDateTime.of(2026, 2, 2, 10, 30, 15, 500), DAILY_FINE);

        assertEquals(2, record.getOverdueDays());
        assertEquals(new BigDecimal("1.00"), record.getFine());
        assertEquals(2, record.overdueDaysOn(LocalDate.of(2026, 2, 10)));
        assertEquals(LocalDateTime.of(2026, 2,2, 10, 30, 15), record.getReturnedAt());
    }

    @Test
    void shouldUseHALF_UPAndTwoDecimals_whenCalculatingFine() {
        BorrowRecord record = newRecord();

        record.markReturned(LocalDateTime.of(2026, 2, 2, 9, 0), new BigDecimal("0.335"));

        assertEquals(2, record.getOverdueDays());
        assertEquals(new BigDecimal("0.67"), record.getFine());
    }

    @Test
    void shouldRejectSecondReturnAndTimeReversal_whenMarkReturned() {
        BorrowRecord record = newRecord();
        assertThrows(IllegalArgumentException.class,
                () -> record.markReturned(LocalDateTime.of(2025, 12, 31, 23, 59), DAILY_FINE));
        assertThrows(IllegalArgumentException.class, () -> record.markReturned(null, DAILY_FINE));
        assertThrows(IllegalArgumentException.class,
                () -> record.markReturned(LocalDateTime.of(2026, 2, 1, 9, 0), new BigDecimal("-0.01")));

        record.markReturned(LocalDateTime.of(2026, 2, 1, 9, 0), DAILY_FINE);
        assertThrows(IllegalArgumentException.class,
                () -> record.markReturned(LocalDateTime.of(2026, 2, 2, 9, 0), DAILY_FINE));
        assertEquals(new BigDecimal("0.50"), record.getFine());
    }

    @Test
    void shouldRestoreValidRecordAndRejectInconsistentSnapshots() {
        LocalDateTime returnedAt = LocalDateTime.of(2026, 2, 2, 10, 0, 0);
        BorrowRecord restored = BorrowRecord.restore("BR000001", "B000001", "R000001",
                BORROWED_AT, DUE_DATE, returnedAt, 2, new BigDecimal("1.00"));
        assertTrue(restored.isReturned());
        assertEquals(2, restored.getOverdueDays());
        assertEquals(new BigDecimal("1.00"), restored.getFine());

        assertThrows(ValidationException.class,
                () -> BorrowRecord.restore("BR000001", "B000001", "R000001",
                        BORROWED_AT, DUE_DATE, null, 1, new BigDecimal("0.00")));
        assertThrows(ValidationException.class,
                () -> BorrowRecord.restore("BR000001", "B000001", "R000001",
                        BORROWED_AT, DUE_DATE, null, 0, new BigDecimal("0.01")));
        assertThrows(ValidationException.class,
                () -> BorrowRecord.restore("BR000001", "B000001", "R000001",
                        BORROWED_AT, DUE_DATE, returnedAt, 3, new BigDecimal("1.50")));
        assertThrows(ValidationException.class,
                () -> BorrowRecord.restore("BR000001", "B000001", "R000001",
                        BORROWED_AT, DUE_DATE, returnedAt, 2, new BigDecimal("1.005")));
        assertThrows(ValidationException.class,
                () -> BorrowRecord.restore("BR000001", "B000001", "R000001",
                        BORROWED_AT, DUE_DATE, LocalDateTime.of(2025, 12, 31, 10, 0), 0,
                        new BigDecimal("0.00")));
    }

    @Test
    void shouldIsolateCopy_whenCopyReturned() {
        BorrowRecord original = newRecord();

        BorrowRecord copy = original.copy();
        copy.markReturned(LocalDateTime.of(2026, 2, 2, 9, 0), DAILY_FINE);

        assertFalse(original.isReturned());
        assertEquals(0, original.getOverdueDays());
        assertTrue(copy.isReturned());
        assertEquals(2, copy.getOverdueDays());
    }
}
