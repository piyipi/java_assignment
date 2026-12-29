package com.library.repository;

import com.library.exception.DataAccessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CsvUtilsTest {

    private static final List<String> HEADER = List.of("id", "name", "note");

    @TempDir
    Path tempDir;

    private Path write(String content) throws IOException {
        Path file = tempDir.resolve("test.csv");
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }

    @Test
    void shouldEscapeOnlyFieldsContainingSpecialCharacters() {
        assertEquals("plain", CsvUtils.escape("plain"));
        assertEquals("\"a,b\"", CsvUtils.escape("a,b"));
        assertEquals("\"a\"\"b\"", CsvUtils.escape("a\"b"));
        assertEquals("\"line1\nline2\"", CsvUtils.escape("line1\nline2"));
        assertEquals("\"line1\rline2\"", CsvUtils.escape("line1\rline2"));
        assertEquals("", CsvUtils.escape(null));
    }

    @Test
    void shouldRoundTripChineseCommasQuotesAndEmbeddedNewlines() throws IOException {
        List<List<String>> rows = List.of(
                List.of("1", "中文,带逗号", "他说\"你好\""),
                List.of("2", "多行\n内容", "普通"));
        String csv = CsvUtils.render(HEADER, rows);
        Path file = write(csv);

        List<CsvUtils.CsvRow> read = CsvUtils.readTable(file, HEADER);

        assertEquals(2, read.size());
        assertEquals(rows.get(0), read.get(0).fields());
        assertEquals(rows.get(1), read.get(1).fields());
        assertEquals(2, read.get(0).lineNumber());
        assertEquals(3, read.get(1).lineNumber());
    }

    @Test
    void shouldSupportCrlfAndQuotedCrlf() throws IOException {
        String csv = "id,name,note\r\n1,\"a,b\",\"line1\r\nline2\"\r\n2,普通,end\r\n";
        Path file = write(csv);

        List<CsvUtils.CsvRow> read = CsvUtils.readTable(file, HEADER);

        assertEquals(2, read.size());
        assertEquals("a,b", read.get(0).fields().get(1));
        assertEquals("line1\nline2", read.get(0).fields().get(2));
        assertEquals("2", read.get(1).fields().get(0));
        assertEquals(4, read.get(1).lineNumber());
    }

    @Test
    void shouldReturnEmptyList_whenFileMissingEmptyOrHeaderOnly() throws IOException {
        Path missing = tempDir.resolve("missing.csv");
        assertTrue(CsvUtils.readTable(missing, HEADER).isEmpty());

        Path zeroBytes = write("");
        assertTrue(CsvUtils.readTable(zeroBytes, HEADER).isEmpty());

        Path headerOnly = write("id,name,note\n");
        assertTrue(CsvUtils.readTable(headerOnly, HEADER).isEmpty());

        Path bomOnly = write("\uFEFF");
        assertThrows(DataAccessException.class, () -> CsvUtils.readTable(bomOnly, HEADER));
    }

    @Test
    void shouldRejectHeaderMismatchWithLineNumber() throws IOException {
        Path file = write("id,name\n1,x\n");

        DataAccessException error = assertThrows(DataAccessException.class,
                () -> CsvUtils.readTable(file, HEADER));

        assertTrue(error.getMessage().contains("表头不匹配"));
        assertTrue(error.getMessage().contains("第 1 行"));
        assertTrue(error.getMessage().contains(file.toString()));
    }

    @Test
    void shouldRejectMalformedCsvSyntaxWithLineNumber() throws IOException {
        DataAccessException unclosed = assertThrows(DataAccessException.class,
                () -> CsvUtils.readTable(write("id,name,note\n1,\"abc,x\n"), HEADER));
        assertTrue(unclosed.getMessage().contains("第 2 行"));
        assertTrue(unclosed.getMessage().contains("未闭合"));

        DataAccessException afterQuote = assertThrows(DataAccessException.class,
                () -> CsvUtils.readTable(write("id,name,note\n1,\"abc\"x,note\n"), HEADER));
        assertTrue(afterQuote.getMessage().contains("第 2 行"));
        assertTrue(afterQuote.getMessage().contains("双引号闭合后"));

        DataAccessException midQuote = assertThrows(DataAccessException.class,
                () -> CsvUtils.readTable(write("id,name,note\n1,ab\"c,note\n"), HEADER));
        assertTrue(midQuote.getMessage().contains("第 2 行"));

        DataAccessException blankLine = assertThrows(DataAccessException.class,
                () -> CsvUtils.readTable(write("id,name,note\n\n1,x,y\n"), HEADER));
        assertTrue(blankLine.getMessage().contains("第 2 行"));
        assertTrue(blankLine.getMessage().contains("空行"));
    }

    @Test
    void shouldParseUnterminatedFinalRowWithoutTrailingNewline() throws IOException {
        Path file = write("id,name,note\n1,abc,def");

        List<CsvUtils.CsvRow> rows = CsvUtils.readTable(file, HEADER);

        assertEquals(1, rows.size());
        assertEquals(List.of("1", "abc", "def"), rows.get(0).fields());
    }

    @Test
    void shouldRejectDirectoryAndWrongRowLengthInRender() {
        assertThrows(DataAccessException.class, () -> CsvUtils.readTable(tempDir, HEADER));
        assertThrows(IllegalArgumentException.class,
                () -> CsvUtils.render(HEADER, List.of(List.of("only", "two"))));
    }
}
