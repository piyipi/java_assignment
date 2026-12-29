package com.library.ui;

import com.library.exception.DataAccessException;
import com.library.exception.LibraryException;
import com.library.model.Book;
import com.library.model.BorrowRecord;
import com.library.model.Reader;
import com.library.service.BookService;
import com.library.service.ReaderService;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * 业务对象到控制台表格文本的展示格式化工具。
 *
 * <p>借阅记录展示会通过服务层查询图书与读者名称（包括已逻辑删除对象），
 * 保证历史记录可读；状态与未归还记录的逾期天数按传入的“当天日期”实时派生。</p>
 */
final class ViewFormatter {

    private static final DateTimeFormatter DISPLAY_DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private ViewFormatter() {
    }

    /**
     * 格式化图书列表表格。
     *
     * @param books 图书列表
     * @return 表格文本
     */
    static String formatBooks(List<Book> books) {
        List<String> headers = List.of("图书编号", "ISBN", "书名", "作者", "分类", "馆藏总数", "可借册数", "状态");
        List<List<String>> rows = new ArrayList<>();
        for (Book book : books) {
            rows.add(List.of(
                    book.getBookId(),
                    book.getIsbn() == null ? "-" : book.getIsbn(),
                    book.getTitle(),
                    book.getAuthor(),
                    book.getCategory(),
                    Integer.toString(book.getTotalCopies()),
                    Integer.toString(book.getAvailableCopies()),
                    book.getStatus().getDisplayName()));
        }
        return TableFormatter.format(headers, rows);
    }

    /**
     * 格式化读者列表表格。
     *
     * @param readers 读者列表
     * @return 表格文本
     */
    static String formatReaders(List<Reader> readers) {
        List<String> headers = List.of("读者编号", "姓名", "电话", "邮箱", "状态", "注册日期");
        List<List<String>> rows = new ArrayList<>();
        for (Reader reader : readers) {
            rows.add(List.of(
                    reader.getReaderId(),
                    reader.getName(),
                    reader.getPhone(),
                    reader.getEmail() == null ? "-" : reader.getEmail(),
                    reader.getStatus().getDisplayName(),
                    reader.getRegisteredDate().toString()));
        }
        return TableFormatter.format(headers, rows);
    }

    /**
     * 格式化借阅记录表格。
     *
     * @param records      借阅记录列表
     * @param bookService  图书服务（解析书名，含已删除图书）
     * @param readerService 读者服务（解析读者姓名，含已删除读者）
     * @param today        用于派生借阅状态与未归还记录逾期天数的当天日期
     * @return 表格文本
     */
    static String formatRecords(List<BorrowRecord> records, BookService bookService,
                                ReaderService readerService, LocalDate today) {
        List<String> headers = List.of(
                "记录编号", "图书编号", "图书名称", "读者编号", "读者姓名",
                "借出时间", "应还日期", "状态", "归还时间", "逾期天数", "罚款(元)");
        List<List<String>> rows = new ArrayList<>();
        for (BorrowRecord record : records) {
            String bookTitle = bookService.findBookIncludingDeleted(record.getBookId())
                    .map(Book::getTitle)
                    .orElse("(未知图书)");
            String readerName = readerService.findReaderIncludingDeleted(record.getReaderId())
                    .map(Reader::getName)
                    .orElse("(未知读者)");
            rows.add(List.of(
                    record.getRecordId(),
                    record.getBookId(),
                    bookTitle,
                    record.getReaderId(),
                    readerName,
                    record.getBorrowedAt().format(DISPLAY_DATE_TIME),
                    record.getDueDate().toString(),
                    record.statusOn(today).getDisplayName(),
                    record.getReturnedAt() == null ? "-" : record.getReturnedAt().format(DISPLAY_DATE_TIME),
                    Integer.toString(record.overdueDaysOn(today)),
                    record.isReturned() ? record.getFine().toPlainString() : "-"));
        }
        return TableFormatter.format(headers, rows);
    }

    /**
     * 展示服务层异常：数据访问异常提示“数据未修改”，其余受控异常直接展示消息。
     *
     * @param io        控制台输出
     * @param exception 受控异常
     */
    static void printError(ConsoleIO io, LibraryException exception) {
        if (exception instanceof DataAccessException) {
            io.println("[错误] 操作失败，数据未修改：" + exception.getMessage());
        } else {
            io.println("[错误] " + exception.getMessage());
        }
    }

    /**
     * 将业务时间格式化为界面展示文本。
     *
     * @param dateTime 业务时间
     * @return {@code yyyy-MM-dd HH:mm:ss} 格式文本
     */
    static String formatDateTime(LocalDateTime dateTime) {
        return dateTime.format(DISPLAY_DATE_TIME);
    }
}
