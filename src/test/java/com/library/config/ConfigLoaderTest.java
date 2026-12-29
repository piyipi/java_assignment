package com.library.config;

import com.library.exception.DataAccessException;
import com.library.exception.ValidationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigLoaderTest {

    @TempDir
    Path tempDir;

    private Path writeConfig(String content) throws IOException {
        Path file = tempDir.resolve("library.properties");
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }

    @Test
    void shouldUseDefaults_whenConfigFileMissingOrNull() {
        ConfigLoader loader = new ConfigLoader();

        assertEquals(BusinessRules.defaults(), loader.load(null));
        assertEquals(BusinessRules.defaults(), loader.load(tempDir.resolve("missing.properties")));
    }

    @Test
    void shouldOverrideOnlySpecifiedKeys_whenConfigPresent() throws IOException {
        Path file = writeConfig("""
                # 自定义规则
                borrow.max-active=2
                loan.period-days=7
                """);

        BusinessRules rules = new ConfigLoader().load(file);

        assertEquals(2, rules.maxActiveLoans());
        assertEquals(7, rules.loanPeriodDays());
        assertEquals(new BigDecimal("0.50"), rules.dailyFineRate());
    }

    @Test
    void shouldNormalizeFineScaleToTwoDecimals_whenConfigUsesOneDecimal() throws IOException {
        Path file = writeConfig("fine.daily-rate=0.5\n");

        BusinessRules rules = new ConfigLoader().load(file);

        assertEquals(new BigDecimal("0.50"), rules.dailyFineRate());
        assertEquals(2, rules.dailyFineRate().scale());
    }

    @Test
    void shouldRejectUnknownKeys_whenLoadingConfig() throws IOException {
        Path file = writeConfig("borrow.max-active=5\nunknown.key=1\nanother.unknown=2\n");

        DataAccessException exception = assertThrows(DataAccessException.class, () -> new ConfigLoader().load(file));

        assertTrue(exception.getMessage().contains("unknown.key"));
        assertTrue(exception.getMessage().contains("another.unknown"));
        assertTrue(exception.getMessage().contains(file.toString()));
    }

    @Test
    void shouldRejectNonNumericOrOutOfRangeValues_whenLoadingConfig() throws IOException {
        assertThrows(DataAccessException.class,
                () -> new ConfigLoader().load(writeConfig("borrow.max-active=abc\n")));
        assertThrows(DataAccessException.class,
                () -> new ConfigLoader().load(writeConfig("borrow.max-active=0\n")));
        assertThrows(DataAccessException.class,
                () -> new ConfigLoader().load(writeConfig("borrow.max-active=101\n")));
        assertThrows(DataAccessException.class,
                () -> new ConfigLoader().load(writeConfig("loan.period-days=0\n")));
        assertThrows(DataAccessException.class,
                () -> new ConfigLoader().load(writeConfig("loan.period-days=366\n")));
        assertThrows(DataAccessException.class,
                () -> new ConfigLoader().load(writeConfig("fine.daily-rate=-0.01\n")));
        assertThrows(DataAccessException.class,
                () -> new ConfigLoader().load(writeConfig("fine.daily-rate=0.505\n")));
        assertThrows(DataAccessException.class,
                () -> new ConfigLoader().load(writeConfig("fine.daily-rate=abc\n")));
        assertThrows(DataAccessException.class,
                () -> new ConfigLoader().load(writeConfig("fine.daily-rate=\n")));
        assertThrows(DataAccessException.class,
                () -> new ConfigLoader().load(writeConfig("borrow.max-active=\n")));
    }

    @Test
    void shouldRejectDirectoryAsConfigFile_whenLoading() {
        DataAccessException exception = assertThrows(DataAccessException.class,
                () -> new ConfigLoader().load(tempDir));

        assertTrue(exception.getMessage().contains("目录"));
    }

    @Test
    void shouldAllowZeroFineAndBoundaryValues_whenValid() throws IOException {
        BusinessRules rules = new ConfigLoader().load(writeConfig("""
                borrow.max-active=100
                loan.period-days=365
                fine.daily-rate=0
                """));

        assertEquals(100, rules.maxActiveLoans());
        assertEquals(365, rules.loanPeriodDays());
        assertEquals(new BigDecimal("0.00"), rules.dailyFineRate());
    }

    @Test
    void shouldRejectInvalidBusinessRulesDirectly() {
        assertThrows(ValidationException.class, () -> new BusinessRules(0, 30, new BigDecimal("0.50")));
        assertThrows(ValidationException.class, () -> new BusinessRules(5, 0, new BigDecimal("0.50")));
        assertThrows(ValidationException.class, () -> new BusinessRules(5, 30, null));
        assertThrows(ValidationException.class, () -> new BusinessRules(5, 30, new BigDecimal("-0.01")));
        assertThrows(ValidationException.class, () -> new BusinessRules(5, 30, new BigDecimal("0.001")));
        assertThrows(ValidationException.class, () -> new BusinessRules(5, 30, new BigDecimal("0.500")));
    }
}
