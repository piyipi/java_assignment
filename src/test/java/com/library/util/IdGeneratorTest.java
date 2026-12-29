package com.library.util;

import com.library.exception.BusinessException;
import com.library.exception.ValidationException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IdGeneratorTest {

    @Test
    void shouldStartAtOneWithZeroPadding_whenNoExistingIds() {
        assertEquals("B000001", IdGenerator.nextId("B", List.of(), "图书"));
        assertEquals("BR000001", IdGenerator.nextId("BR", List.of(), "借阅记录"));
    }

    @Test
    void shouldUseMaxSuffixPlusOneIncludingDeletedIds_whenExistingIdsPresent() {
        assertEquals("R000004", IdGenerator.nextId("R", List.of("R000001", "R000003", "R000002"), "读者"));
        assertEquals("B000002", IdGenerator.nextId("B", List.of("B000001"), "图书"));
    }

    @Test
    void shouldRejectGeneration_whenSequenceExhausted() {
        assertThrows(BusinessException.class,
                () -> IdGenerator.nextId("B", List.of("B999999"), "图书"));
    }

    @Test
    void shouldValidateAndNormalizeFields() {
        assertEquals("9787111123456", ValidationUtils.normalizeIsbn(" 978-7-111-12345-6 "));
        assertNull(ValidationUtils.normalizeIsbn("  "));
        assertNull(ValidationUtils.normalizeEmail(" "));
        assertEquals("a@b.com", ValidationUtils.normalizeEmail(" a@b.com "));
        assertThrows(ValidationException.class, () -> ValidationUtils.normalizeIsbn("12345"));
        assertThrows(ValidationException.class, () -> ValidationUtils.normalizePhone("123"));
        assertThrows(ValidationException.class, () -> ValidationUtils.requireText("x".repeat(6), "字段", 5));
        assertThrows(ValidationException.class, () -> ValidationUtils.requireId("X000001", "B", "图书编号"));
    }
}
