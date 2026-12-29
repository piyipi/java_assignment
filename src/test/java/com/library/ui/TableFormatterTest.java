package com.library.ui;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TableFormatterTest {

    @Test
    void shouldMeasureDisplayWidthWithWideChineseCharacters() {
        assertEquals(3, TableFormatter.displayWidth("abc"));
        assertEquals(6, TableFormatter.displayWidth("中文AB"));
        assertEquals(0, TableFormatter.displayWidth(""));
    }

    @Test
    void shouldFormatAlignedTableWithHeaderAndRows() {
        String table = TableFormatter.format(
                List.of("编号", "姓名"),
                List.of(List.of("B000001", "张三"), List.of("B000002", "李四")));

        String[] lines = table.split("\n");
        assertEquals(5, lines.length);
        assertTrue(lines[0].startsWith("+"));
        assertTrue(lines[1].contains("编号") && lines[1].contains("姓名"));
        assertTrue(lines[1].endsWith("|"));
        assertTrue(lines[2].startsWith("+"));
        assertTrue(lines[3].contains("B000001") && lines[3].contains("张三"));
        assertTrue(lines[4].contains("B000002") && lines[4].contains("李四"));
    }

    @Test
    void shouldRejectRowWithDifferentColumnCount() {
        assertThrows(IllegalArgumentException.class,
                () -> TableFormatter.format(List.of("A", "B"), List.of(List.of("only-one"))));
    }
}
